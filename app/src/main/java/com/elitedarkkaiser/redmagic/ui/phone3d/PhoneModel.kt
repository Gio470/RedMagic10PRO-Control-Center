package com.elitedarkkaiser.redmagic.ui.phone3d

import org.json.JSONObject
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * The phone model as scripts/make_phone_model.py writes it: a binary glTF file, read only as far as
 * that script goes. One root that scales millimetres to metres, a child for each part that moves on
 * its own, and for each of those one mesh, split by material. A child that slides says how far.
 */
internal class PhoneModel(
    val parts: List<Part>,
    /** Model units to metres. */
    val scale: Float,
    /** Where each named node sits in the phone, in millimetres. */
    val nodes: Map<String, FloatArray>,
    /** How far each node that slides goes from there, as what it shows goes from off to on. */
    val slides: Map<String, FloatArray>,
) {
    class Material(
        val base: FloatArray,
        val metal: Float,
        val rough: Float,
        /** What the shader does with it: an index into [KINDS], uKind in phone.frag. */
        val kind: Int,
        /** Laid over what is behind it, after everything solid. */
        val blend: Boolean,
    )

    /** One draw call's worth: the triangles of one node that share a material. */
    class Part(
        val node: String,
        val material: Material,
        val positions: ByteBuffer,
        val normals: ByteBuffer,
        val uvs: ByteBuffer,
        val indices: ByteBuffer,
        val indexCount: Int,
        /** GL_UNSIGNED_SHORT or GL_UNSIGNED_INT, as the file has it. */
        val indexType: Int,
    )

    companion object {
        const val ROTOR = "fan_rotor"

        /** The material kinds, in the order phone.frag numbers them. */
        val KINDS = listOf(
            "plain", "led_fan", "led_logo", "display", "fan_blur", "glow_fan", "glow_logo", "glass", "fan_cavity",
            "led_trigger", "glow_trigger",
        )

        private const val GLB = 0x46546C67
        private const val JSON = 0x4E4F534A
        private const val BIN = 0x004E4942

        fun read(bytes: ByteArray): PhoneModel {
            val file = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            require(file.getInt(0) == GLB) { "not a GLB file" }
            var json: JSONObject? = null
            var binAt = -1
            var at = 12
            while (at + 8 <= bytes.size) {
                val length = file.getInt(at)
                when (file.getInt(at + 4)) {
                    JSON -> json = JSONObject(String(bytes, at + 8, length, Charsets.UTF_8))
                    BIN -> binAt = at + 8
                }
                at += 8 + length
            }
            val gltf = requireNotNull(json) { "no JSON chunk" }
            require(binAt >= 0) { "no binary chunk" }

            val views = gltf.getJSONArray("bufferViews")
            val accessors = gltf.getJSONArray("accessors")
            fun data(accessor: Int): ByteBuffer {
                val view = views.getJSONObject(accessors.getJSONObject(accessor).getInt("bufferView"))
                val length = view.getInt("byteLength")
                return ByteBuffer.allocateDirect(length).order(ByteOrder.nativeOrder()).apply {
                    put(bytes, binAt + view.optInt("byteOffset"), length)
                    position(0)
                }
            }

            val materials = gltf.getJSONArray("materials").let { list ->
                List(list.length()) { i ->
                    val m = list.getJSONObject(i)
                    val pbr = m.getJSONObject("pbrMetallicRoughness")
                    val base = pbr.getJSONArray("baseColorFactor")
                    Material(
                        base = FloatArray(4) { base.getDouble(it).toFloat() },
                        metal = pbr.getDouble("metallicFactor").toFloat(),
                        rough = pbr.getDouble("roughnessFactor").toFloat(),
                        kind = KINDS.indexOf(m.optJSONObject("extras")?.optString("kind")).coerceAtLeast(0),
                        blend = m.optString("alphaMode") == "BLEND",
                    )
                }
            }

            val allNodes = gltf.getJSONArray("nodes")
            val root = allNodes.getJSONObject(
                gltf.getJSONArray("scenes").getJSONObject(gltf.optInt("scene")).getJSONArray("nodes").getInt(0)
            )
            val meshes = gltf.getJSONArray("meshes")
            val parts = ArrayList<Part>()
            val nodes = HashMap<String, FloatArray>()
            val slides = HashMap<String, FloatArray>()
            val children = root.getJSONArray("children")
            for (c in 0 until children.length()) {
                val node = allNodes.getJSONObject(children.getInt(c))
                val name = node.getString("name")
                val move = node.optJSONArray("translation")
                nodes[name] = FloatArray(3) { move?.getDouble(it)?.toFloat() ?: 0f }
                node.optJSONObject("extras")?.optJSONArray("slide")?.let { slide ->
                    slides[name] = FloatArray(3) { slide.getDouble(it).toFloat() }
                }
                val primitives = meshes.getJSONObject(node.getInt("mesh")).getJSONArray("primitives")
                for (p in 0 until primitives.length()) {
                    val primitive = primitives.getJSONObject(p)
                    val attributes = primitive.getJSONObject("attributes")
                    val indices = accessors.getJSONObject(primitive.getInt("indices"))
                    parts += Part(
                        node = name,
                        material = materials[primitive.getInt("material")],
                        positions = data(attributes.getInt("POSITION")),
                        normals = data(attributes.getInt("NORMAL")),
                        uvs = data(attributes.getInt("TEXCOORD_0")),
                        indices = data(primitive.getInt("indices")),
                        indexCount = indices.getInt("count"),
                        indexType = indices.getInt("componentType"),
                    )
                }
            }
            return PhoneModel(
                // Stable, so the laid-over parts keep the order the file gives them.
                parts = parts.sortedBy { it.material.blend },
                scale = root.optJSONArray("scale")?.getDouble(0)?.toFloat() ?: 1f,
                nodes = nodes,
                slides = slides,
            )
        }
    }
}

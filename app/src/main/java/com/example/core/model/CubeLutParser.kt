package com.example.core.model

import java.io.File
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToInt

/**
 * Parsed 3D `.cube` LUT table (Adobe / DaVinci Resolve standard `.cube` format)
 * with trilinear RGB interpolation and domain normalization.
 */
data class CubeLutData(
  val id: String,
  val title: String,
  val size: Int,
  val domainMin: FloatArray = floatArrayOf(0f, 0f, 0f),
  val domainMax: FloatArray = floatArrayOf(1f, 1f, 1f),
  /** Flattened RGB triplets of length `size * size * size * 3` ordered by `(b * size + g) * size + r`. */
  val tableRgb: FloatArray,
) {
  init {
    require(size in 2..65) { "Unsupported 3D LUT cube size: $size" }
    require(tableRgb.size == size * size * size * 3) {
      "Expected ${size * size * size * 3} RGB floats, got ${tableRgb.size}"
    }
  }

  /**
   * Trilinear lookup for normalized RGB in `[0f..1f]`.
   */
  fun sampleRgb(r: Float, g: Float, b: Float): Triple<Float, Float, Float> {
    val nr = normalizeAxis(r, domainMin[0], domainMax[0])
    val ng = normalizeAxis(g, domainMin[1], domainMax[1])
    val nb = normalizeAxis(b, domainMin[2], domainMax[2])

    val maxIdx = size - 1
    val rf = nr * maxIdx
    val gf = ng * maxIdx
    val bf = nb * maxIdx

    val r0 = floor(rf.toDouble()).toInt().coerceIn(0, maxIdx)
    val g0 = floor(gf.toDouble()).toInt().coerceIn(0, maxIdx)
    val b0 = floor(bf.toDouble()).toInt().coerceIn(0, maxIdx)
    val r1 = (r0 + 1).coerceAtMost(maxIdx)
    val g1 = (g0 + 1).coerceAtMost(maxIdx)
    val b1 = (b0 + 1).coerceAtMost(maxIdx)

    val dr = (rf - r0).coerceIn(0f, 1f)
    val dg = (gf - g0).coerceIn(0f, 1f)
    val db = (bf - b0).coerceIn(0f, 1f)

    fun read(ri: Int, gi: Int, bi: Int, channel: Int): Float {
      val idx = ((bi * size + gi) * size + ri) * 3 + channel
      return tableRgb[idx]
    }

    fun lerp(a: Float, c: Float, t: Float): Float = a + (c - a) * t

    fun trilinear(ch: Int): Float {
      val c000 = read(r0, g0, b0, ch)
      val c100 = read(r1, g0, b0, ch)
      val c010 = read(r0, g1, b0, ch)
      val c110 = read(r1, g1, b0, ch)
      val c001 = read(r0, g0, b1, ch)
      val c101 = read(r1, g0, b1, ch)
      val c011 = read(r0, g1, b1, ch)
      val c111 = read(r1, g1, b1, ch)

      val c00 = lerp(c000, c100, dr)
      val c10 = lerp(c010, c110, dr)
      val c01 = lerp(c001, c101, dr)
      val c11 = lerp(c011, c111, dr)

      val c0 = lerp(c00, c10, dg)
      val c1 = lerp(c01, c11, dg)
      return lerp(c0, c1, db).coerceIn(0f, 1f)
    }

    return Triple(trilinear(0), trilinear(1), trilinear(2))
  }

  /**
   * Resamples the parsed N^3 cube into packed `(targetSize * targetSize) x targetSize` RGBA8 tile
   * matching GPU `sampleLut17` coordinates `(b * size + r, g)`.
   */
  fun toPackedRgbaBytes(targetSize: Int = 17): ByteArray {
    val width = targetSize * targetSize
    val bytes = ByteArray(width * targetSize * 4)
    val denom = (targetSize - 1).coerceAtLeast(1).toFloat()
    for (gIdx in 0 until targetSize) {
      val gf = gIdx / denom
      for (bIdx in 0 until targetSize) {
        val bf = bIdx / denom
        for (rIdx in 0 until targetSize) {
          val rf = rIdx / denom
          val (outR, outG, outB) = sampleRgb(rf, gf, bf)
          val x = bIdx * targetSize + rIdx
          val offset = (gIdx * width + x) * 4
          bytes[offset] = (outR * 255f).roundToInt().coerceIn(0, 255).toByte()
          bytes[offset + 1] = (outG * 255f).roundToInt().coerceIn(0, 255).toByte()
          bytes[offset + 2] = (outB * 255f).roundToInt().coerceIn(0, 255).toByte()
          bytes[offset + 3] = 255.toByte()
        }
      }
    }
    return bytes
  }

  /**
   * Converts the `.cube` LUT into a studio [LutPreset] with derived swatch colors so it integrates
   * cleanly into selectors, project persistence, and preview/export parity.
   */
  fun toLutPreset(category: String = "Cube 3D"): LutPreset {
    val (sr, sg, sb) = sampleRgb(0.15f, 0.15f, 0.15f)
    val (mr, mg, mb) = sampleRgb(0.50f, 0.50f, 0.50f)
    val (hr, hg, hb) = sampleRgb(0.85f, 0.85f, 0.85f)
    val shortCode =
      title
        .replace(Regex("[^A-Za-z0-9]"), "")
        .uppercase()
        .take(4)
        .ifBlank { "CUBE" }
    return LutPreset(
      id = id,
      name = title,
      shortCode = shortCode,
      category = category,
      shadowColorArgb = argbFromNormalized(sr, sg, sb),
      midtoneColorArgb = argbFromNormalized(mr, mg, mb),
      highlightColorArgb = argbFromNormalized(hr, hg, hb),
      isCustom = true,
    )
  }

  override fun equals(other: Any?): Boolean {
    if (this === other) return true
    if (other !is CubeLutData) return false
    return id == other.id &&
      title == other.title &&
      size == other.size &&
      domainMin.contentEquals(other.domainMin) &&
      domainMax.contentEquals(other.domainMax) &&
      tableRgb.contentEquals(other.tableRgb)
  }

  override fun hashCode(): Int {
    var result = id.hashCode()
    result = 31 * result + title.hashCode()
    result = 31 * result + size
    result = 31 * result + domainMin.contentHashCode()
    result = 31 * result + domainMax.contentHashCode()
    result = 31 * result + tableRgb.contentHashCode()
    return result
  }

  companion object {
    private fun normalizeAxis(value: Float, minVal: Float, maxVal: Float): Float {
      val span = maxVal - minVal
      if (abs(span) < 1e-6f) return value.coerceIn(0f, 1f)
      return ((value - minVal) / span).coerceIn(0f, 1f)
    }

    private fun argbFromNormalized(r: Float, g: Float, b: Float): Long {
      val ri = (r * 255f).roundToInt().coerceIn(0, 255).toLong()
      val gi = (g * 255f).roundToInt().coerceIn(0, 255).toLong()
      val bi = (b * 255f).roundToInt().coerceIn(0, 255).toLong()
      return 0xFF000000L or (ri shl 16) or (gi shl 8) or bi
    }
  }
}

/**
 * Runtime registry mapping custom `.cube` LUT IDs to parsed [CubeLutData] so GPU texture caching
 * renders real 3D cube tables rather than only parametric LUT approximations.
 */
object CubeLutRegistry {
  private val cubesById = ConcurrentHashMap<String, CubeLutData>()

  fun register(cube: CubeLutData) {
    cubesById[cube.id] = cube
  }

  fun findById(id: String?): CubeLutData? =
    if (id.isNullOrBlank()) null else cubesById[id]

  fun all(): List<CubeLutData> = cubesById.values.toList()

  fun remove(id: String) {
    cubesById.remove(id)
  }

  fun clear() {
    cubesById.clear()
  }
}

/**
 * Parses standard `.cube` 3D LUT files (`LUT_3D_SIZE`, `TITLE`, `DOMAIN_MIN`, `DOMAIN_MAX`).
 */
object CubeLutParser {
  fun parseFile(file: File, customId: String? = null): Result<CubeLutData> =
    runCatching {
      require(file.exists() && file.isFile) { "Archivo .cube no encontrado: ${file.absolutePath}" }
      val content = file.readText()
      val fallbackTitle = file.nameWithoutExtension.ifBlank { "Custom LUT" }
      val resolvedId = customId ?: "cube_${fallbackTitle.lowercase().replace(Regex("[^a-z0-9_]+"), "_")}"
      parse(content = content, id = resolvedId, fallbackTitle = fallbackTitle).getOrThrow()
    }

  fun parse(
    content: String,
    id: String,
    fallbackTitle: String = "Custom .cube LUT",
  ): Result<CubeLutData> =
    runCatching {
      var title = fallbackTitle
      var lutSize: Int? = null
      val domainMin = floatArrayOf(0f, 0f, 0f)
      val domainMax = floatArrayOf(1f, 1f, 1f)
      val samples = ArrayList<Float>()

      for (rawLine in content.lineSequence()) {
        val noComment = rawLine.substringBefore('#').trim()
        if (noComment.isEmpty()) continue

        when {
          noComment.startsWith("TITLE", ignoreCase = true) -> {
            val rawTitle = noComment.substring(5).trim().trim('"').trim()
            if (rawTitle.isNotBlank()) title = rawTitle
          }
          noComment.startsWith("LUT_3D_SIZE", ignoreCase = true) -> {
            val sizeToken = noComment.substring("LUT_3D_SIZE".length).trim().split(Regex("\\s+")).firstOrNull()
            val parsedSize = sizeToken?.toIntOrNull()
              ?: error("LUT_3D_SIZE inválido en archivo .cube")
            require(parsedSize in 2..65) { "LUT_3D_SIZE fuera de rango (2..65): $parsedSize" }
            lutSize = parsedSize
          }
          noComment.startsWith("LUT_1D_SIZE", ignoreCase = true) -> {
            error("Solo se soportan LUTs 3D (.cube LUT_3D_SIZE)")
          }
          noComment.startsWith("DOMAIN_MIN", ignoreCase = true) -> {
            val parts = noComment.substring("DOMAIN_MIN".length).trim().split(Regex("\\s+"))
            if (parts.size >= 3) {
              domainMin[0] = parts[0].toFloat()
              domainMin[1] = parts[1].toFloat()
              domainMin[2] = parts[2].toFloat()
            }
          }
          noComment.startsWith("DOMAIN_MAX", ignoreCase = true) -> {
            val parts = noComment.substring("DOMAIN_MAX".length).trim().split(Regex("\\s+"))
            if (parts.size >= 3) {
              domainMax[0] = parts[0].toFloat()
              domainMax[1] = parts[1].toFloat()
              domainMax[2] = parts[2].toFloat()
            }
          }
          else -> {
            val parts = noComment.split(Regex("\\s+"))
            if (parts.size == 3) {
              val r = parts[0].toFloatOrNull()
              val g = parts[1].toFloatOrNull()
              val b = parts[2].toFloatOrNull()
              if (r != null && g != null && b != null) {
                samples.add(r)
                samples.add(g)
                samples.add(b)
              }
            }
          }
        }
      }

      val resolvedSize = lutSize ?: error("Falta la cabecera LUT_3D_SIZE en el archivo .cube")
      val expectedFloats = resolvedSize * resolvedSize * resolvedSize * 3
      require(samples.size == expectedFloats) {
        "Se esperaban ${expectedFloats / 3} tripletas RGB para LUT ${resolvedSize}x${resolvedSize}x$resolvedSize, " +
          "pero se encontraron ${samples.size / 3}"
      }
      CubeLutData(
        id = id,
        title = title,
        size = resolvedSize,
        domainMin = domainMin,
        domainMax = domainMax,
        tableRgb = samples.toFloatArray(),
      )
    }
}

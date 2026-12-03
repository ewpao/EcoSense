package com.ecosense.app.feature.advisor

import java.text.Normalizer
import java.util.Locale
import kotlinx.serialization.Serializable

internal enum class AdvisorDimension {
    LENGTH, TIME, ILLUMINANCE, ACCELERATION, FREQUENCY, ANGLE, INTENSITY,
    MASS, STIFFNESS, DAMPING, AREA, TEMPERATURE, CONDUCTIVITY, POWER,
    POWER_DENSITY, SOUND_LEVEL, A_WEIGHTED_LEVEL, ANTENNA_GAIN
}

internal enum class AdvisorUnit(
    val symbol: String,
    val dimension: AdvisorDimension,
    val scale: Double,
    pattern: String,
    private val offset: Double = 0.0
) {
    DBA("dB(A)", AdvisorDimension.A_WEIGHTED_LEVEL, 1.0, """db\s*\(\s*a\s*\)|dba"""),
    DBI("dBi", AdvisorDimension.ANTENNA_GAIN, 1.0, "dbi"),
    DB("dB", AdvisorDimension.SOUND_LEVEL, 1.0, """db(?!\s*\()|分贝"""),
    WATT_DENSITY("W/m²", AdvisorDimension.POWER_DENSITY, 1.0, """w\s*/\s*m\s*\^?2"""),
    MICRO_WATT_DENSITY("μW/cm²", AdvisorDimension.POWER_DENSITY, 0.01, """[μu]w\s*/\s*cm\s*\^?2"""),
    WATT_CONDUCTIVITY("W/(m·K)", AdvisorDimension.CONDUCTIVITY, 1.0, """w\s*/\s*\(\s*m\s*[·*⋅]?\s*k\s*\)"""),
    ACCELERATION("m/s²", AdvisorDimension.ACCELERATION, 1.0, """m\s*/\s*s\s*\^?2|米每二次方秒"""),
    GRAVITY("g", AdvisorDimension.ACCELERATION, 9.80665, "g"),
    DAMPING("N·s/m", AdvisorDimension.DAMPING, 1.0, """n\s*[·*⋅]?\s*s\s*/\s*m"""),
    STIFFNESS("N/m", AdvisorDimension.STIFFNESS, 1.0, """n\s*/\s*m"""),
    SQUARE_METRE("m²", AdvisorDimension.AREA, 1.0, """m\s*\^?2|平方米"""),
    MILLIMETRE("mm", AdvisorDimension.LENGTH, 0.001, "mm|毫米"),
    CENTIMETRE("cm", AdvisorDimension.LENGTH, 0.01, "cm|厘米|公分"),
    METRE("m", AdvisorDimension.LENGTH, 1.0, "m|米"),
    HOUR("h", AdvisorDimension.TIME, 3600.0, "h|小时"),
    MINUTE("min", AdvisorDimension.TIME, 60.0, "min|分钟|分(?!贝)"),
    SECOND("s", AdvisorDimension.TIME, 1.0, "s|秒钟|秒"),
    KILOLUX("klx", AdvisorDimension.ILLUMINANCE, 1000.0, "klx|千勒克斯"),
    LUX("lx", AdvisorDimension.ILLUMINANCE, 1.0, "lx|勒克斯"),
    GIGAHERTZ("GHz", AdvisorDimension.FREQUENCY, 1e9, "ghz|吉赫兹"),
    MEGAHERTZ("MHz", AdvisorDimension.FREQUENCY, 1e6, "mhz|兆赫兹"),
    KILOHERTZ("kHz", AdvisorDimension.FREQUENCY, 1000.0, "khz|千赫兹"),
    HERTZ("Hz", AdvisorDimension.FREQUENCY, 1.0, "hz|赫兹"),
    CANDELA("cd", AdvisorDimension.INTENSITY, 1.0, "cd|坎德拉"),
    CELSIUS("℃", AdvisorDimension.TEMPERATURE, 1.0, """°\s*c|摄氏度""", 273.15),
    KELVIN("K", AdvisorDimension.TEMPERATURE, 1.0, "k|开尔文"),
    DEGREE("°", AdvisorDimension.ANGLE, 1.0, """°(?!\s*c)|度"""),
    KILOGRAM("kg", AdvisorDimension.MASS, 1.0, "kg|千克|公斤"),
    MILLIWATT("mW", AdvisorDimension.POWER, 0.001, "mw|毫瓦"),
    WATT("W", AdvisorDimension.POWER, 1.0, "w|瓦");

    internal val pattern = "(?:$pattern)"
    private val aliases = Regex(this.pattern)

    fun matches(text: String) = aliases.matches(text)

    fun convert(value: Double, target: AdvisorUnit): Double? {
        if (dimension != target.dimension) return null
        val canonical = value * scale + offset
        if (dimension == AdvisorDimension.TEMPERATURE && canonical < 0.0) return null
        return ((canonical - target.offset) / target.scale).takeIf(Double::isFinite)
    }
}

@Serializable
internal data class AdvisorQuantity(val value: Double, val unit: AdvisorUnit) {
    fun inUnit(target: AdvisorUnit): Double? = unit.convert(value, target)
}

internal data class LocatedAdvisorQuantity(val quantity: AdvisorQuantity, val range: IntRange)

internal const val ADVISOR_NUMBER = """[+-]?(?:\d+(?:\.\d+)?|\.\d+)(?:e[+-]?\d+)?"""
private val units = AdvisorUnit.entries.joinToString("|") { it.pattern }
private const val UNIT_END = """(?![a-z0-9/^·²³])"""
private val quantityPattern = Regex("""(?<![0-9.])($ADVISOR_NUMBER)\s*($units)$UNIT_END""")
private val targetPattern = Regex("""^(?:等于|换算(?:成|为)?|转换(?:成|为)?|转成|转为|换成|改成|到|为|是|有|等效于|[=?]\s*)\s*(?:多少)?\s*($units)$UNIT_END""")

internal fun normalizeAdvisorText(text: String): String =
    Normalizer.normalize(text, Normalizer.Form.NFKC).replace('−', '-').lowercase(Locale.ROOT).trim()

internal fun advisorQuantities(normalized: String): List<LocatedAdvisorQuantity> =
    quantityPattern.findAll(normalized).mapNotNull { match ->
        val value = match.groupValues[1].toDoubleOrNull()?.takeIf(Double::isFinite) ?: return@mapNotNull null
        val unit = AdvisorUnit.entries.firstOrNull { it.matches(match.groupValues[2]) } ?: return@mapNotNull null
        LocatedAdvisorQuantity(AdvisorQuantity(value, unit), match.range)
    }.toList()

internal fun advisorUnitConversion(text: String, readings: List<LocatedAdvisorQuantity>): String? {
    val input = readings.singleOrNull() ?: return null
    val tail = text.substring(input.range.last + 1).trimStart()
    val targetText = targetPattern.find(tail)?.groupValues?.get(1) ?: return null
    val target = AdvisorUnit.entries.first { it.matches(targetText) }
    val (value, source) = input.quantity
    val result = source.convert(value, target)
        ?: return "这个换算缺少可直接转换的条件。请确认 ${source.symbol} 和 ${target.symbol} 是否表示同一物理量。"
    return "单位换算\n${advisorCalculationNumber(value)} ${source.symbol} = ${advisorCalculationNumber(result, 6)} ${target.symbol}。"
}

internal fun advisorCalculationNumber(value: Double, precision: Int = 4): String {
    val magnitude = kotlin.math.abs(value)
    if (magnitude in 1e-6..<0.1 || precision != 4 && magnitude in 0.1..<1e7) {
        return String.format(Locale.ROOT, "%.${maxOf(6, precision)}f", value).trimEnd('0').trimEnd('.')
    }
    return formatAiNumber(value, null)
}

package com.ecosense.app.core.model

enum class PollutionType(val labelZh: String, val defaultUnit: String) {
    NOISE("噪声", "dB(A)"),
    LIGHT("光污染", "lx"),
    VIBRATION("环境振动", "m/s²"),
    THERMAL("热环境", "℃"),
    ELECTROMAGNETIC("电磁辐射", "V/m")
}

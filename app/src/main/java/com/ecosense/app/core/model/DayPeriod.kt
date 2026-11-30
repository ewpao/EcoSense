package com.ecosense.app.core.model

enum class DayPeriod(val labelZh: String) {
    DAYTIME("昼间"),
    NIGHTTIME("夜间"),
    PRE_CURFEW("熄灯时段前"),
    CURFEW("熄灯时段"),
    UNSPECIFIED("未指定")
}

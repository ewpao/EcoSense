package com.ecosense.app.core.model

enum class EvaluationStatus(val labelZh: String) {
    COMPLIANT("达标"),
    WARNING("临界"),
    EXCEEDED("超限"),
    UNABLE_TO_EVALUATE("暂无法评价")
}

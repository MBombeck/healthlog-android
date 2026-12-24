package dev.healthlog.android.util

import java.text.Collator

private val digits = Regex("[0-9]+|[^0-9]+")

/** `String.localizedStandardCompare`: the order a person expects, letters by their language and "10" behind "9". */
fun localizedStandardCompare(one: String, other: String): Int {
    val collator = Collator.getInstance(AppLanguage.current.formattingLocale).apply { strength = Collator.TERTIARY }
    val left = digits.findAll(one).map { it.value }.toList()
    val right = digits.findAll(other).map { it.value }.toList()
    for ((first, second) in left.zip(right)) {
        val bothNumbers = first[0].isDigit() && second[0].isDigit()
        val order = if (bothNumbers) first.toBigInteger().compareTo(second.toBigInteger()) else collator.compare(first, second)
        if (order != 0) return order
    }
    return left.size.compareTo(right.size)
}

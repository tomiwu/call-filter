package io.github.tomiwu.callfilter.core

import arrow.core.Option

/**
 * The 7 caller categories of ADR 0008. The order is the order of the ADR table.
 * [key] is the class name in the model file (`scripts/ml/model/callerclf.bin`).
 */
enum class CallerCategory(
    val label: String,
    val key: String,
) {
    Courier("Courier", "courier"),
    KnownPerson("Known person", "known_person"),
    ClinicOrOffice("Clinic or office", "clinic_or_office"),
    Marketing("Marketing", "marketing"),
    Finance("Finance offer", "finance"),
    BankFraud("Bank fraud", "bank_fraud"),
    Other("Other", "other"),
    ;

    /** True for a class that lets the call pass. */
    fun isPassClass(): Boolean = this in PASS_CLASSES

    /** True for a class that drops the call. */
    fun isDropClass(): Boolean = this in DROP_CLASSES
}

/** The category with this model key, or none. */
fun categoryOfKey(key: String): Option<CallerCategory> =
    Option.fromNullable(CallerCategory.entries.firstOrNull { category -> category.key == key })

private val PASS_CLASSES: Set<CallerCategory> =
    setOf(CallerCategory.Courier, CallerCategory.KnownPerson, CallerCategory.ClinicOrOffice)

private val DROP_CLASSES: Set<CallerCategory> =
    setOf(CallerCategory.Marketing, CallerCategory.Finance, CallerCategory.BankFraud)

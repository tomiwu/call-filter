package io.github.tomiwu.callfilter.core

/** The 7 caller categories of ADR 0008. The order is the order of the ADR table. */
enum class CallerCategory(
    val label: String,
) {
    Courier("Courier"),
    KnownPerson("Known person"),
    ClinicOrOffice("Clinic or office"),
    Marketing("Marketing"),
    Finance("Finance offer"),
    BankFraud("Bank fraud"),
    Other("Other"),
    ;

    /** True for a class that lets the call pass. */
    fun isPassClass(): Boolean = this in PASS_CLASSES

    /** True for a class that drops the call. */
    fun isDropClass(): Boolean = this in DROP_CLASSES
}

private val PASS_CLASSES: Set<CallerCategory> =
    setOf(CallerCategory.Courier, CallerCategory.KnownPerson, CallerCategory.ClinicOrOffice)

private val DROP_CLASSES: Set<CallerCategory> =
    setOf(CallerCategory.Marketing, CallerCategory.Finance, CallerCategory.BankFraud)

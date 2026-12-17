package nz.eloque.quits.domain

/**
 * A user-defined, group-scoped entry category. Built-in preset categories are app-defined and live
 * outside the domain (they need no sync); only custom categories a user creates are [Category]
 * instances synced with the group. [icon] is a stable icon key resolved to a drawable by the UI;
 * [color] is packed ARGB.
 */
class Category(
    override val id: CategoryId,
    val name: String,
    val icon: String,
    val color: Long,
) : Entity<CategoryId>()

/** Ids of the built-in categories, which the UI names and draws. */
object PresetCategoryIds {
    val GROCERIES = CategoryId("groceries")
    val DINING = CategoryId("dining")
    val TRANSPORT = CategoryId("transport")
    val ACCOMMODATION = CategoryId("accommodation")
    val ENTERTAINMENT = CategoryId("entertainment")
    val SHOPPING = CategoryId("shopping")
    val UTILITIES = CategoryId("utilities")
    val HEALTH = CategoryId("health")
    val TRAVEL = CategoryId("travel")
    val GIFTS = CategoryId("gifts")
    val OTHER = CategoryId("other")

    val INCOME_REFUND = CategoryId("income_refund")
    val INCOME_REIMBURSEMENT = CategoryId("income_reimbursement")
    val INCOME_SALARY = CategoryId("income_salary")
    val INCOME_RENTAL = CategoryId("income_rental")
    val INCOME_GIFT = CategoryId("income_gift")
    val INCOME_OTHER = CategoryId("income_other")
}

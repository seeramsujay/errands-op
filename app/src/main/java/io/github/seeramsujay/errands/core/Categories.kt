package io.github.seeramsujay.errands.core

data class ItemCategory(
    val id: String,
    val label: String,
    val perishableByDefault: Boolean = false,
    val keywords: List<String> = emptyList(),
)

/**
 * Category catalogue shared by the editors and the keyword classifier used for
 * items arriving from Home Assistant (which only carry free text).
 * Order matters: earlier categories win ties ("ice cream" is frozen, not dairy).
 */
object Categories {
    const val GENERIC = "generic"

    val all: List<ItemCategory> = listOf(
        ItemCategory("frozen", "Frozen", true, listOf("ice cream", "gelato", "frozen", "popsicle", "ice", "kulfi", "sorbet", "peas frozen", "fries")),
        ItemCategory("dairy", "Dairy", true, listOf("milk", "yogurt", "yoghurt", "curd", "cheese", "butter", "paneer", "cream", "ghee", "dahi", "buttermilk")),
        ItemCategory("produce", "Fresh produce", false, listOf("apple", "banana", "tomato", "onion", "potato", "spinach", "lettuce", "carrot", "fruit", "vegetable", "veggies", "lemon", "garlic", "ginger", "coriander", "mango", "grapes", "cucumber")),
        ItemCategory("bakery", "Bakery", false, listOf("bread", "bun", "cake", "croissant", "bagel", "muffin", "pav")),
        ItemCategory("pharmacy", "Pharmacy", false, listOf("medicine", "tablet", "paracetamol", "vitamin", "prescription", "syrup", "bandage", "antiseptic", "ointment", "pharmacy")),
        ItemCategory("personal_care", "Personal care", false, listOf("shampoo", "soap", "toothpaste", "toothbrush", "deodorant", "razor", "conditioner", "lotion", "sanitary")),
        ItemCategory("hardware", "Hardware", false, listOf("screw", "nail", "drill", "hammer", "wrench", "bulb", "tape", "glue", "wire", "cable", "battery", "batteries", "paint", "hex key", "plug")),
        ItemCategory("admin_errand", "Admin & documents", false, listOf("passport", "license", "licence", "rto", "bank", "post office", "attestation", "notary", "aadhaar", "pan card", "document", "courier")),
        ItemCategory("snacks", "Snacks", false, listOf("chips", "biscuit", "cookie", "chocolate", "namkeen", "snack")),
        ItemCategory("groceries", "Groceries", false, listOf("rice", "flour", "atta", "sugar", "salt", "oil", "dal", "lentil", "pasta", "cereal", "coffee", "tea", "spice", "eggs", "egg")),
        ItemCategory("organic", "Organic"),
        ItemCategory("health", "Health"),
        ItemCategory("tools", "Tools"),
        ItemCategory("cables", "Cables & electronics"),
        ItemCategory("documents", "Documents"),
        ItemCategory(GENERIC, "Anything"),
    )

    private val byId = all.associateBy { it.id }

    fun label(id: String): String = byId[id]?.label ?: id.replace('_', ' ').replaceFirstChar { it.uppercase() }
    fun get(id: String): ItemCategory = byId[id] ?: byId.getValue(GENERIC)
    fun isKnown(id: String) = id in byId

    private val nonAlnum = Regex("[^a-z0-9 ]")
    private val spaces = Regex("\\s+")

    /** Whole-word / phrase match so "creamer" doesn't become dairy via "cream". */
    fun classify(text: String): ItemCategory {
        val normalized = " " + text.lowercase().replace(nonAlnum, " ").replace(spaces, " ").trim() + " "
        for (category in all) {
            for (k in category.keywords) {
                if (normalized.contains(" $k ") || normalized.contains(" ${k}s ") || normalized.contains(" ${k}es ")) {
                    return category
                }
            }
        }
        return byId.getValue(GENERIC)
    }
}

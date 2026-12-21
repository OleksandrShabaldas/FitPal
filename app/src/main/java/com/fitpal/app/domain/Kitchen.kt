package com.fitpal.app.domain

import com.fitpal.app.domain.model.PlannedRecipe
import com.fitpal.app.domain.model.RecipeStep

/**
 * What cooking mode's two shelves know about food and tools (spec 22, feature 2): which group and icon an ingredient
 * gets, which icon a tool gets, and the tools a step's text mentions when the AI didn't list them. Offline word lists.
 */
object Kitchen {
    enum class FoodIcon { MEAT, FISH, EGG, MILK, CHEESE, BUTTER, LEAF, BERRY, BREAD, GRAIN, JAR, SHAKER, DROP, CUP }

    enum class Group(val label: String) {
        PROTEIN("Meat and fish"), DAIRY("Dairy and eggs"), PRODUCE("Fruit and veg"), GRAINS("Bread and grains"), CUPBOARD("Cupboard")
    }

    enum class ToolIcon { PAN, POT, BOWL, WHISK, SPATULA, KNIFE, BOARD, OVEN, BLENDER, SPOON }

    private class Food(val icon: FoodIcon, val group: Group, vararg val terms: String)

    // Order matters: "peanut butter" is a jar before it's butter, "coconut milk" a jar before it's milk.
    private val FOODS = listOf(
        Food(FoodIcon.JAR, Group.CUPBOARD, "peanut butter", "almond butter", "nut butter", "coconut milk", "stock", "broth", "sauce", "honey", "jam", "syrup", "mustard", "ketchup", "mayo*", "pesto", "vinegar", "paste", "canned", "nut", "almond", "walnut", "cashew", "seed", "chocolate", "cocoa"),
        Food(FoodIcon.DROP, Group.CUPBOARD, "oil", "water"),
        Food(FoodIcon.SHAKER, Group.CUPBOARD, "salt", "pepper", "powder", "spice", "spices", "seasoning", "paprika", "cumin", "cinnamon", "oregano", "thyme", "curry", "sugar", "flakes", "vanilla", "yeast", "turmeric"),
        Food(FoodIcon.FISH, Group.PROTEIN, "fish", "salmon", "tuna", "cod", "trout", "prawn", "shrimp", "mackerel", "sardine", "hake", "pollock"),
        Food(FoodIcon.MEAT, Group.PROTEIN, "chicken", "beef", "pork", "turkey", "ham", "bacon", "sausage", "mince", "steak", "lamb", "duck", "meat", "tofu", "tempeh", "seitan"),
        Food(FoodIcon.BUTTER, Group.DAIRY, "butter", "ghee", "margarine"),
        Food(FoodIcon.EGG, Group.DAIRY, "egg", "egg white"),
        Food(FoodIcon.CHEESE, Group.DAIRY, "cheese", "mozzarella", "feta", "parmesan", "cheddar", "quark", "tvaroh", "bryndza", "halloumi", "ricotta"),
        Food(FoodIcon.MILK, Group.DAIRY, "milk", "yogurt", "yoghurt", "cream", "skyr", "kefir"),
        Food(FoodIcon.BREAD, Group.GRAINS, "bread", "toast", "bun", "roll", "tortilla", "wrap", "pita", "baguette", "bagel"),
        Food(FoodIcon.GRAIN, Group.GRAINS, "rice", "pasta", "spaghetti", "noodle", "oat", "flour", "couscous", "bulgur", "quinoa", "gnocchi", "barley", "polenta", "breadcrumb*", "lentil", "bean", "chickpea"),
        Food(FoodIcon.BERRY, Group.PRODUCE, "berry", "berries", "blueberr*", "strawberr*", "raspberr*", "apple", "banana", "pear", "quince", "orange", "cherry", "cherries", "grape", "mango", "peach", "plum", "pineapple"),
        Food(FoodIcon.CUP, Group.CUPBOARD, "coffee", "espresso", "tea", "juice", "wine"),
        Food(
            FoodIcon.LEAF, Group.PRODUCE, "onion", "garlic", "tomato", "potato", "carrot", "spinach", "lettuce", "salad", "broccoli", "cauliflower",
            "cucumber", "courgette", "zucchini", "aubergine", "eggplant", "mushroom", "cabbage", "leek", "celery", "pea", "corn", "pumpkin", "avocado",
            "lemon", "lime", "ginger", "herb", "basil", "parsley", "coriander", "dill", "chive", "bell pepper", "pepper, red", "beetroot", "kale", "asparagus", "vegetable"
        )
    )

    private fun foodOf(name: String): Food? {
        if (TextMatch.containsAny(name, listOf("bell pepper", "red pepper", "green pepper", "yellow pepper", "chilli pepper"))) return FOODS.last()
        return FOODS.firstOrNull { TextMatch.containsAny(name, it.terms.toList()) }
    }

    fun icon(name: String): FoodIcon = foodOf(name)?.icon ?: FoodIcon.JAR
    fun group(name: String): Group = foodOf(name)?.group ?: Group.CUPBOARD

    private val SIZE = """(?:(large|small|medium|big|deep|wide|non-?stick|heavy|shallow|mixing|baking|frying|sauce|cutting|chopping|chef's|sharp|wooden|slotted|roasting|serving)[\s-]+)?(?:(large|small|baking|frying|non-?stick|mixing|sauce)[\s-]+)?"""
    private val TOOLS = Regex(
        """(?<!\p{L})$SIZE(frying pan|saucepan|skillet|wok|pan|pot|casserole|bowl|whisk|spatula|knife|board|oven|air fryer|microwave|blender|food processor|grater|colander|sieve|baking sheet|baking tray|tray|sheet|baking dish|dish|foil|thermometer|peeler|toaster|rolling pin|masher|spoon|tongs|jar|lid)s?(?!\p{L})""",
        RegexOption.IGNORE_CASE
    )

    /** The tools a step's words mention ("in a small pot" → "Small pot"). */
    fun toolsIn(text: String): List<String> = TOOLS.findAll(text)
        .map { it.value.trim().lowercase().removeSuffix("s").replaceFirstChar { c -> c.uppercase() } }
        .filterNot { it.lowercase() in setOf("sheet", "dish", "lid", "jar") }
        .distinct().toList()

    fun toolsOf(step: RecipeStep): List<String> = step.tools.ifEmpty { toolsIn(step.title + ". " + step.text) }

    /** Every tool of the recipe once; "Pan" goes when "Large pan" is there. */
    fun toolsOf(r: PlannedRecipe): List<String> {
        val all = r.steps.flatMap { toolsOf(it) }.distinctBy { it.lowercase() }
        return all.filter { t -> all.none { o -> o.length > t.length && o.lowercase().endsWith(" " + t.lowercase()) } }
    }

    fun toolIcon(name: String): ToolIcon {
        fun has(vararg t: String) = t.any { name.contains(it, ignoreCase = true) }
        return when {
            has("saucepan", "pot", "casserole", "cooker") -> ToolIcon.POT
            has("board") -> ToolIcon.BOARD
            has("oven", "fryer", "microwave", "tray", "sheet", "dish", "tin", "toaster", "foil") -> ToolIcon.OVEN
            has("pan", "skillet", "wok") -> ToolIcon.PAN
            has("whisk") -> ToolIcon.WHISK
            has("spatula", "tongs", "turner") -> ToolIcon.SPATULA
            has("knife", "peeler", "scissors", "grater") -> ToolIcon.KNIFE
            has("blender", "processor", "mixer") -> ToolIcon.BLENDER
            has("bowl", "colander", "sieve", "plate") -> ToolIcon.BOWL
            else -> ToolIcon.SPOON
        }
    }
}

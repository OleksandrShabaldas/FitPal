package com.fitpal.app.domain

/**
 * Is this food a drink? — so a logged Coca-Cola or juice is measured in ml and counts toward
 * hydration, gets drink presets, and can be let through by the fasting drink rule.
 *
 * The AI says so itself for photo/describe results; this is the shared fallback for everything that
 * only has a name (database and barcode foods, a model that left the flag out). Whole-word matching
 * ([TextMatch]) — the old substring check turned chocolate into cola, steak into tea and watermelon
 * into water. A few food phrases that contain a drink word are ruled out first.
 */
object Drinks {
    /** Food names that contain a drink word but aren't drinks. Checked first. */
    private val notDrinks = listOf(
        "chocolate", "milk chocolate", "chocolate spread", "coffee cake", "tea cake", "teacake", "tea loaf",
        "watermelon", "watercress", "water chestnut", "in water", "in brine", "baking soda", "soda bread",
        "cocoa powder", "cocoa nibs", "nectarine", "vinegar", "wine sauce", "red wine sauce", "beer-battered",
        "beer batter", "rum cake", "rum baba", "milk bread", "condensed milk", "powdered milk", "milk powder",
        "dry milk", "milk roll", "jelly", "ice cream", "ice lolly", "popsicle", "sorbet", "yogurt", "yoghurt",
        "cheese", "porridge", "oatmeal", "cereal", "pudding", "sauce", "soup", "broth powder", "stock cube",
        "jam", "gummy", "gummies", "candy", "cookie", "biscuit", "cake", "pie", "tart", "muffin", "monster munch"
    )

    /** Things you drink. Brands and Central-European / Ukrainian names included. */
    private val drinkWords = listOf(
        // water
        "water", "sparkling water", "mineral water", "minerálka", "minerálna voda", "minerální voda", "voda",
        "вода", "мінеральна вода", "rajec", "bonaqua", "mattoni", "evian", "vittel", "borjomi", "san pellegrino",
        // coffee
        "coffee", "káv*", "kava", "кава", "кофе", "espresso", "ristretto", "doppio", "americano", "long black",
        "latte", "cappuccino", "flat white", "cortado", "macchiato", "mocha", "frappuccino", "frappe", "frappé",
        "cold brew", "iced coffee", "café", "cafe au lait",
        // tea
        "tea", "čaj", "чай", "chai", "matcha latte", "iced tea", "ice tea", "kombucha", "yerba mate", "mate",
        "club-mate", "rooibos", "earl grey",
        // soft & energy drinks
        "cola", "coca-cola", "cocacola", "coke", "pepsi", "kofola", "fanta", "sprite", "7up", "7-up", "mountain dew",
        "dr pepper", "ginger ale", "ginger beer", "tonic", "soda", "lemonade", "limonáda", "limonada",
        "лимонад", "soft drink", "energy drink", "red bull", "monster", "rockstar", "celsius", "burn",
        "hell energy", "big shock", "semtex", "gatorade", "powerade", "isostar", "prime hydration",
        "sports drink", "енергетик",
        // dairy & plant drinks, shakes
        "milk", "mlieko", "mléko", "mleko", "молоко", "kefir", "kefír", "кефір", "кефир", "ayran", "lassi",
        "buttermilk", "acidko", "ryazhenka", "ряжанка", "oat milk", "almond milk", "soy milk", "soya milk",
        "rice milk", "coconut milk drink", "milkshake*", "shake", "protein shake", "smoothie", "hot chocolate",
        "chocolate milk", "cocoa", "kakao", "какао",
        // juices & traditional drinks
        "juice", "džús", "dzus", "šťáva", "sok", "сік", "сок", "nectar", "kompot", "компот", "uzvar",
        "узвар", "mors", "морс", "kvass", "kvas", "квас", "kissel", "кисіль",
        // alcohol
        "beer", "pivo", "пиво", "lager", "ale", "ipa", "stout", "pilsner", "radler", "cider", "wine", "víno",
        "vino", "вино", "prosecco", "champagne", "cava", "spritz", "aperol", "vodka", "горілка", "horilka",
        "whisky", "whiskey", "rum", "gin", "gin and tonic", "tequila", "liqueur", "slivovice", "slivovica",
        "becherovka", "fernet", "mojito", "margarita", "negroni", "cocktail", "mulled wine", "svařák", "grog",
        // generic
        "drink", "beverage", "nápoj", "напій", "напиток"
    )

    /** Names that are a drink outright — enough to overrule a model that said "isDrink": false. */
    private val strongDrinks = listOf(
        "water", "coffee", "espresso", "americano", "latte", "cappuccino", "flat white", "tea", "juice",
        "coca-cola", "coke", "pepsi", "kofola", "fanta", "sprite", "red bull", "monster", "beer", "wine",
        "milkshake*", "smoothie", "protein shake", "kombucha", "kefir", "lemonade", "energy drink",
        "kava", "káv*", "čaj", "чай", "кава", "пиво", "вино", "сік", "сок", "квас"
    )

    /** Heuristic: is this food likely a drink (measured in ml, counts toward water)? */
    fun isDrink(name: String, category: String?): Boolean {
        if (category != null && TextMatch.containsAny(category, listOf("drink", "beverage", "drinks", "beverages"))) return true
        // USDA's own naming: "Beverages, coffee, brewed …".
        if (name.trim().startsWith("beverages", ignoreCase = true)) return true
        if (TextMatch.containsAny(name, notDrinks) && !TextMatch.containsAny(name, strongPhrases)) return false
        return TextMatch.containsAny(name, drinkWords)
    }

    /** True when the name alone leaves no doubt it's a drink (a model's explicit "false" loses to it). */
    fun isDefinitelyDrink(name: String): Boolean =
        TextMatch.containsAny(name, strongDrinks) &&
            (!TextMatch.containsAny(name, notDrinks) || TextMatch.containsAny(name, strongPhrases))

    /** Drink phrases that contain a "not a drink" word but are drinks after all. */
    private val strongPhrases = listOf("hot chocolate", "chocolate milk", "chocolate shake", "chocolate milkshake", "milkshake*")

    /**
     * Drinks that really have no calories: water of any kind, black coffee, plain tea, diet and zero
     * sodas, ice. A 0 kcal answer for one of these is right, not a gap to fill from the food database
     * (that's how tap water used to come back as 160 kcal). Anything with milk, sugar, syrup, juice,
     * cream or a sweet drink word in its name doesn't count.
     */
    fun isZeroCalorie(name: String): Boolean {
        if (TextMatch.containsAny(name, iceWords)) return !TextMatch.containsAny(name, notDrinks + caloricDrinkWords)
        if (!isDrink(name, null)) return false
        if (TextMatch.containsAny(name, dietDrinks)) return !TextMatch.containsAny(name, listOf("milk", "cream", "latte", "cappuccino"))
        if (TextMatch.containsAny(name, caloricDrinkWords)) return false
        return TextMatch.containsAny(name, zeroCalorieWords)
    }

    private val iceWords = listOf("ice", "ice cube", "ice cubes", "лід", "лед")

    /** Diet / zero drinks — 0 kcal whatever else their name says (checked before the sweet words). */
    private val dietDrinks = listOf(
        "diet coke", "diet cola", "diet pepsi", "diet soda", "coke zero", "cola zero", "cocacola zero", "cola light", "coca-cola light", "coke light",
        "pepsi max", "pepsi zero", "sprite zero", "fanta zero", "kofola zero", "zero sugar", "sugar free", "sugar-free",
        "no sugar", "bez cukru", "без цукру"
    )

    /** Words that put calories into a drink that would otherwise be plain. */
    private val caloricDrinkWords = listOf(
        "milk", "cream", "creamer", "sugar", "sugared", "sweet", "sweetened", "syrup", "honey", "juice", "nectar",
        "latte", "cappuccino", "flat white", "cortado", "macchiato", "mocha", "frappe", "frappé", "frappuccino",
        "cocoa", "chocolate", "condensed", "lemonade", "smoothie", "shake", "kefir", "kombucha", "chai",
        "bubble tea", "iced tea", "ice tea", "tonic", "coconut water", "vitamin water", "flavoured", "flavored",
        "beer", "wine", "liqueur", "cider", "energy drink", "s mlékem", "s mliekom", "з молоком", "s cukrem",
        "s cukrom", "з цукром", "з медом"
    )

    /** Plain drinks with nothing in them. */
    private val zeroCalorieWords = listOf(
        "water", "tap water", "still water", "sparkling water", "mineral water", "soda water", "seltzer", "club soda",
        "minerálka", "minerálna voda", "minerální voda", "voda", "вода", "мінеральна вода",
        "rajec", "bonaqua", "mattoni", "evian", "vittel", "borjomi", "san pellegrino",
        "coffee", "black coffee", "filter coffee", "brewed coffee", "káv*", "kava", "кава", "кофе",
        "espresso", "ristretto", "doppio", "americano", "long black",
        "tea", "black tea", "green tea", "white tea", "herbal tea", "fruit tea", "mint tea", "rooibos", "earl grey",
        "oolong", "čaj", "чай"
    )

    /**
     * Plain water of any kind — tap, still, sparkling, mineral, a water brand — with nothing in it. A day
     * with only water logged has nothing for an AI overview to talk about (the 4 Nov review, #3). Coffee,
     * tea, diet sodas and flavoured, vitamin or coconut water are not plain water.
     */
    fun isPlainWater(name: String): Boolean {
        if (!isDrink(name, null)) return false
        if (!TextMatch.containsAny(name, plainWaterWords)) return false
        return !TextMatch.containsAny(name, caloricDrinkWords + coffeeTeaWords + dietDrinks)
    }

    private val plainWaterWords = listOf(
        "water", "tap water", "still water", "sparkling water", "mineral water", "soda water", "seltzer", "club soda",
        "minerálka", "minerálna voda", "minerální voda", "voda", "вода", "мінеральна вода",
        "rajec", "bonaqua", "mattoni", "evian", "vittel", "borjomi", "san pellegrino"
    )

    private val coffeeTeaWords = listOf(
        "coffee", "espresso", "ristretto", "doppio", "americano", "long black", "káv*", "kava", "кава", "кофе",
        "tea", "rooibos", "earl grey", "oolong", "čaj", "чай"
    )

    /** Water per 100 ml for a drink, estimated from its macros (most of a drink is water). */
    fun estimateWaterPer100(carbs: Float, protein: Float, fat: Float): Float {
        val solids = (carbs + protein + fat).coerceAtLeast(0f)
        return (100f - solids).coerceIn(50f, 100f)
    }
}

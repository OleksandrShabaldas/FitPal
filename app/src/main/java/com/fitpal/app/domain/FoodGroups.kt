package com.fitpal.app.domain

/**
 * What an ingredient mostly is, in one word: FitLand grows fields from grain, trees from vegetables and
 * fruit, and its card tasks ask for fish, beans or berries (docs/redesign/game/spec.md).
 *
 * Every food prompt asks the AI for it (`"group"`); this reads the answer leniently and guesses from the
 * name when there is none (meals from before 2.23, database and barcode foods, hand-typed food). Whole
 * words only ([TextMatch]), the most specific lists first: "peanut butter" is a nut, "apple pie" a sweet.
 */
object FoodGroups {
    const val GRAIN = "grain"
    const val VEG = "veg"
    const val FRUIT = "fruit"
    const val MEAT = "meat"
    const val FISH = "fish"
    const val EGG = "egg"
    const val DAIRY = "dairy"
    const val LEGUME = "legume"
    const val NUT = "nut"
    const val SWEET = "sweet"
    const val FAT = "fat"
    const val DRINK = "drink"
    const val OTHER = "other"

    val ALL = listOf(GRAIN, VEG, FRUIT, MEAT, FISH, EGG, DAIRY, LEGUME, NUT, SWEET, FAT, DRINK, OTHER)

    /** The rule every food prompt carries, so the wording is the same everywhere. */
    const val PROMPT_RULE = "group = what the item mostly is, exactly one of: grain (bread, rice, pasta, oats, potatoes), " +
        "veg, fruit, meat, fish, egg, dairy, legume (beans, lentils, tofu), nut (nuts, seeds), sweet, fat (oil, butter), drink, other."

    /** The AI's word as one of [ALL], or null when it's missing or unknown. */
    fun clean(value: String?): String? {
        val v = value?.trim()?.lowercase()?.takeIf { it.isNotEmpty() } ?: return null
        if (v in ALL) return v
        return when (v.removeSuffix("s")) {
            "vegetable", "veggie", "salad", "herb", "mushroom" -> VEG
            "berry", "berrie" -> FRUIT
            "poultry", "chicken", "beef", "pork" -> MEAT
            "seafood", "shellfish" -> FISH
            "egg" -> EGG
            "milk", "cheese", "yogurt", "yoghurt" -> DAIRY
            "bean", "pulse", "tofu", "soy" -> LEGUME
            "seed", "nut" -> NUT
            "cereal", "bread", "starch", "potato", "pasta", "rice", "carb", "grain" -> GRAIN
            "sugar", "dessert", "candy", "sweet" -> SWEET
            "oil", "butter", "fat" -> FAT
            "beverage", "drink" -> DRINK
            "fruit" -> FRUIT
            "meat" -> MEAT
            "condiment", "sauce", "spice", "other" -> OTHER
            else -> null
        }
    }

    /** [stored] (what the AI said) or a guess from the name. Never null. */
    fun of(name: String, stored: String? = null): String = clean(stored) ?: guess(name)

    fun guess(name: String): String = LISTS.firstOrNull { (_, words) -> TextMatch.containsAny(name, words) }?.first
        ?: if (Drinks.isDrink(name, null)) DRINK else OTHER

    /** A dish that is only partly its grain ("Pizza" with no ingredient list): how much of its weight counts. */
    fun grainShare(name: String): Float = if (TextMatch.containsAny(name, MIXED)) 0.5f else 1f

    private val MIXED = listOf(
        "pizza", "sandwich", "burger", "cheeseburger", "hamburger", "wrap", "burrito", "taco", "quesadilla", "lasagne", "lasagna",
        "risotto", "sushi", "dumpling", "gyoza", "ravioli", "tortellini", "pierogi", "pirohy", "varenyky", "hot dog", "kebab", "doner", "gyros", "carbonara", "bolognese"
    )

    /** Checked top to bottom: exceptions and compounds first, then the plain words. */
    private val LISTS: List<Pair<String, List<String>>> = listOf(
        OTHER to listOf("fish sauce", "oyster sauce", "soy sauce", "chicken stock", "beef stock", "vegetable stock", "stock cube", "bouillon", "broth", "vinegar", "ketchup", "mustard", "salt", "baking soda", "baking powder", "yeast", "gelatin", "protein powder", "whey"),
        NUT to listOf("peanut butter", "almond butter", "nut butter", "tahini", "peanut", "almond", "walnut", "hazelnut", "cashew", "pistachio", "pecan", "macadamia", "brazil nut", "pine nut", "nut", "mixed nuts", "trail mix", "sunflower seed", "pumpkin seed", "sesame", "chia", "flaxseed", "linseed", "flax", "hemp seed", "poppy seed", "orech*", "горіх*"),
        FAT to listOf("olive oil", "sunflower oil", "rapeseed oil", "coconut oil", "frying oil", "vegetable oil", "oil", "butter", "margarine", "ghee", "lard", "mayonnaise", "mayo", "aioli", "dressing", "vinaigrette", "maslo", "олія"),
        DRINK to listOf("oat milk", "almond milk", "soy milk", "soya milk", "rice milk", "orange juice", "apple juice", "fruit juice", "smoothie", "milkshake*", "hot chocolate", "beer", "wine", "coffee", "latte", "cappuccino", "espresso", "tea", "cola", "lemonade"),
        SWEET to listOf("chocolate", "cake", "cheesecake", "cookie", "brownie", "ice cream", "gelato", "sorbet", "candy", "sweets", "donut", "doughnut", "pastry", "croissant", "pudding", "cupcake", "muffin", "tiramisu", "macaron", "dessert", "mousse", "fudge", "waffle", "pie", "tart", "strudel", "sugar", "honey", "syrup", "jam", "marmalade", "nutella", "caramel", "marshmallow", "gummy", "gummies", "biscuit", "wafer", "baklava", "halva", "whipped cream"),
        // Beans that are eaten as a vegetable, before the pulses claim every "beans".
        VEG to listOf("green bean", "french bean", "string bean", "runner bean", "bean sprout", "snow pea", "sugar snap"),
        LEGUME to listOf("tofu", "tempeh", "edamame", "hummus", "falafel", "chickpea", "lentil", "kidney bean", "black bean", "white bean", "baked bean", "butter bean", "broad bean", "mung bean", "beans", "split pea", "dal", "daal", "fazul*", "čočk*", "šošovic*", "квасол*", "сочевиц*"),
        FISH to listOf("salmon", "tuna", "cod", "haddock", "trout", "mackerel", "herring", "sardine", "anchovy", "anchovies", "carp", "pike", "sea bass", "sea bream", "halibut", "tilapia", "pollock", "hake", "shrimp", "prawn", "crab", "lobster", "mussel", "clam", "oyster", "scallop", "squid", "calamari", "octopus", "seafood", "fish", "fish fillet", "fish fingers", "surimi", "caviar", "ryba", "losos", "риба", "лосось"),
        EGG to listOf("egg", "omelette", "omelet", "frittata", "scrambled eggs", "vajce", "vajíč*", "vejce", "яйц*"),
        VEG to listOf("sweet potato", "green bean", "butternut squash", "pea", "sugar snap", "tomato", "tomatoes", "cherry tomato", "cucumber", "lettuce", "salad", "spinach", "kale", "rocket", "arugula", "chard", "cabbage", "sauerkraut", "kimchi", "broccoli", "cauliflower", "brussels sprout", "carrot", "beetroot", "beet", "radish", "turnip", "parsnip", "celery", "celeriac", "leek", "onion", "spring onion", "shallot", "garlic", "ginger", "pepper", "bell pepper", "paprika", "chilli", "chili", "jalapeno", "aubergine", "eggplant", "courgette", "zucchini", "squash", "pumpkin", "mushroom", "champignon", "asparagus", "artichoke", "corn", "sweetcorn", "avocado", "olive", "pickle", "gherkin", "capers", "seaweed", "nori", "bok choy", "pak choi", "bamboo shoot", "bean sprout", "herbs", "parsley", "basil", "dill", "coriander", "cilantro", "chives", "mint", "vegetable", "veggies", "guacamole", "salsa", "ratatouille", "zelenin*", "paradajk*", "rajč*", "uhork*", "okurk*", "mrkv*", "kapust*", "овоч*", "помідор*", "огірк*", "капуст*", "моркв*"),
        FRUIT to listOf("apple", "banana", "orange", "mandarin", "tangerine", "clementine", "grapefruit", "lemon", "lime", "pear", "peach", "nectarine", "apricot", "plum", "cherry", "cherries", "grape", "raisin", "sultana", "date", "fig", "prune", "mango", "pineapple", "papaya", "kiwi", "melon", "watermelon", "pomegranate", "passion fruit", "lychee", "persimmon", "strawberry", "strawberries", "raspberry", "raspberries", "blueberry", "blueberries", "blackberry", "blackberries", "blackcurrant", "redcurrant", "gooseberry", "gooseberries", "cranberry", "cranberries", "berry", "berries", "rhubarb", "dried fruit", "fruit", "applesauce", "jablk*", "banán*", "ovoc*", "яблук*", "фрукт*", "ягод*"),
        GRAIN to listOf("bread", "toast", "baguette", "ciabatta", "sourdough", "roll", "bun", "bagel", "pita", "naan", "tortilla", "flatbread", "crispbread", "cracker", "rice cake", "rice", "risotto", "pasta", "spaghetti", "penne", "macaroni", "fusilli", "tagliatelle", "lasagne", "lasagna", "noodle", "ramen", "udon", "gnocchi", "couscous", "bulgur", "quinoa", "buckwheat", "barley", "millet", "spelt", "rye", "oat", "oats", "oatmeal", "porridge", "muesli", "granola", "cornflakes", "cereal", "flour", "semolina", "polenta", "breadcrumbs", "dumpling", "pancake", "crepe", "potato", "potatoes", "fries", "chips", "mashed potato", "hash brown", "crisps", "popcorn", "pretzel", "chlieb", "chleba", "chléb", "ryž*", "rýž*", "cestovin*", "těstovin*", "zemiak*", "brambor*", "knedl*", "halušk*", "хліб*", "рис", "гречк*", "картопл*", "макарон*", "вареник*") + MIXED,
        MEAT to listOf("chicken", "turkey", "duck", "goose", "beef", "steak", "veal", "pork", "ham", "bacon", "sausage", "salami", "prosciutto", "chorizo", "pepperoni", "lamb", "mutton", "venison", "rabbit", "liver", "mince", "minced meat", "ground meat", "meatball", "schnitzel", "ribs", "pastrami", "pate", "pâté", "jerky", "meat", "goulash", "kurac*", "kuře*", "kurč*", "hovädz*", "hověz*", "bravč*", "vepř*", "šunk*", "klobás*", "курк*", "курятин*", "яловичин*", "свинин*", "ковбас*", "м'яс*"),
        DAIRY to listOf("cheese", "mozzarella", "parmesan", "feta", "cheddar", "gouda", "brie", "camembert", "ricotta", "mascarpone", "halloumi", "cream cheese", "cottage cheese", "quark", "curd", "skyr", "yogurt", "yoghurt", "kefir", "buttermilk", "milk", "cream", "sour cream", "creme fraiche", "labneh", "syr", "tvaroh", "bryndza", "jogurt", "smotan*", "сир", "йогурт", "сметан*", "молок*")
    )
}

package com.oinky.core

import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode
import java.util.Currency
import java.util.Locale

/**
 * Maps the many ways people write a currency ("rm", "RM", "ringgit", "S$", "¥") to ISO 4217 codes.
 */
object Currencies {

    /** Commonly used ISO codes shown first in pickers. */
    val common = listOf(
        "SGD", "MYR", "USD", "EUR", "GBP", "JPY", "CNY", "HKD", "TWD", "KRW",
        "THB", "IDR", "PHP", "VND", "INR", "AUD", "NZD", "CAD", "CHF",
    )

    /** Shown without decimals even where ISO says 2: nobody writes ¥1,500.00 or Rp15.000,00. */
    private val zeroDecimal = setOf("JPY", "KRW", "VND", "IDR", "TWD", "CLP", "ISK", "HUF", "UGX", "PYG", "LAK", "KHR", "MMK")

    fun fractionDigits(code: String): Int = when {
        code in zeroDecimal -> 0
        code in custom -> 2
        else -> runCatching { Currency.getInstance(code).defaultFractionDigits }.getOrDefault(2).let { if (it < 0) 2 else it }
    }

    /** User-defined currencies (set by the app from settings). */
    @Volatile var custom: Map<String, CustomCurrency> = emptyMap()

    /**
     * Every currency some country uses today (about 160), from the platform's ISO 4217 data.
     * Retired ones (DEM, FRF…) and funds/metals (XAU, XDR…) are left out.
     */
    val allCodes: List<String> by lazy {
        Locale.getISOCountries().mapNotNull { iso ->
            runCatching { Currency.getInstance(Locale.Builder().setRegion(iso).build())?.currencyCode }.getOrNull()
        }.filter { it != "XXX" }.toSortedSet().toList()
    }

    /** Countries using each currency, English names, e.g. EUR -> [Austria, Belgium, …]. */
    val countriesByCode: Map<String, List<String>> by lazy {
        Locale.getISOCountries().mapNotNull { iso ->
            val code = runCatching { Currency.getInstance(Locale.Builder().setRegion(iso).build())?.currencyCode }.getOrNull()
            code?.let { it to Locale.Builder().setRegion(iso).build().getDisplayCountry(Locale.ENGLISH) }
        }.groupBy({ it.first }, { it.second })
    }

    fun isKnown(code: String) = code in custom || code in allCodes

    fun name(code: String): String = custom[code]?.name
        ?: runCatching { Currency.getInstance(code).getDisplayName(Locale.ENGLISH) }.getOrNull()
        ?: code

    fun symbol(code: String): String? = custom[code]?.symbol?.takeIf { it.isNotBlank() } ?: symbols[code]

    val symbols: Map<String, String> = mapOf(
        "SGD" to "S$", "MYR" to "RM", "USD" to "$", "EUR" to "€", "GBP" to "£",
        "JPY" to "¥", "CNY" to "CN¥", "HKD" to "HK$", "TWD" to "NT$", "KRW" to "₩",
        "THB" to "฿", "IDR" to "Rp", "PHP" to "₱", "VND" to "₫", "INR" to "₹",
        "AUD" to "A$", "NZD" to "NZ$", "CAD" to "C$", "CHF" to "CHF",
        "TRY" to "₺", "ILS" to "₪", "RUB" to "₽", "UAH" to "₴", "NGN" to "₦", "BDT" to "৳",
        "BRL" to "R$", "ZAR" to "R", "PLN" to "zł", "CZK" to "Kč", "HUF" to "Ft",
        "SEK" to "kr", "NOK" to "kr", "DKK" to "kr", "ISK" to "kr", "MXN" to "MX$",
        "AED" to "AED", "SAR" to "SAR", "BND" to "B$", "MOP" to "MOP$", "KHR" to "៛",
        "LAK" to "₭", "MNT" to "₮", "LKR" to "Rs", "NPR" to "Rs", "PKR" to "Rs",
    )

    /**
     * Lower-case alias -> ISO code. Aliases may contain symbols. Ambiguous ones pick the most
     * likely reading for a Southeast Asia based user ("$" is resolved against the main currency
     * by the parser, "¥" defaults to JPY, "rm" is ringgit while "rmb" is yuan).
     */
    val aliases: Map<String, String> = buildMap {
        fun add(code: String, vararg names: String) = names.forEach { put(it.lowercase(), code) }
        add("MYR", "rm", "myr", "ringgit", "ringgits")
        add("SGD", "sgd", "s$", "sg$", "sing dollar", "sing dollars")
        add("USD", "usd", "us$", "u.s.$")
        add("EUR", "eur", "€", "euro", "euros")
        add("GBP", "gbp", "£", "pound", "pounds", "quid")
        add("JPY", "jpy", "¥", "yen", "円")
        add("CNY", "cny", "rmb", "cn¥", "yuan", "元", "块")
        add("HKD", "hkd", "hk$")
        add("TWD", "twd", "nt$", "ntd")
        add("KRW", "krw", "₩", "won")
        add("THB", "thb", "฿", "baht")
        add("IDR", "idr", "rp", "rupiah")
        add("PHP", "php", "₱", "peso", "pesos")
        add("VND", "vnd", "₫", "dong")
        add("INR", "inr", "₹", "rs", "rupee", "rupees")
        add("AUD", "aud", "a$", "au$")
        add("NZD", "nzd", "nz$")
        add("CAD", "cad", "c$", "ca$")
        add("CHF", "chf", "franc", "francs")
        // More travel currencies. Only unambiguous names: lowercase codes that are also English
        // words ("all", "pen", "top", "try", "cup"…) are deliberately absent; type those in capitals.
        add("TRY", "₺", "lira", "liras")
        add("ILS", "₪", "shekel", "shekels")
        add("RUB", "₽", "rub", "ruble", "rubles", "rouble", "roubles")
        add("UAH", "₴", "uah", "hryvnia")
        add("AED", "aed", "dirham", "dirhams", "dhs")
        add("SAR", "sar", "riyal", "riyals")
        add("QAR", "qar")
        add("ZAR", "zar", "rand")
        add("BRL", "brl", "r$", "reais", "real brasileiro")
        add("MXN", "mxn", "mx$")
        add("SEK", "sek")
        add("NOK", "nok")
        add("DKK", "dkk")
        add("ISK", "isk")
        add("PLN", "pln", "zł", "zloty", "zlotys")
        add("CZK", "czk", "kč", "koruna")
        add("HUF", "huf", "forint", "forints")
        add("BND", "bnd", "b$")
        add("MOP", "mop$")
        add("KHR", "khr", "៛", "riel", "riels")
        add("LAK", "lak", "₭")
        add("MMK", "mmk", "kyat", "kyats")
        add("BDT", "bdt", "৳", "taka")
        add("LKR", "lkr")
        add("NPR", "npr")
        add("PKR", "pkr")
        add("MNT", "mnt", "₮", "tugrik")
        add("NGN", "ngn", "₦", "naira")
        add("KES", "kes", "shilling", "shillings")
        add("EGP", "egp")
        add("ARS", "ars")
        add("CLP", "clp")
        add("COP", "cop")
    }

    /**
     * Resolve a token to a currency code. Built-in and [extra] (user) aliases match in any case;
     * any other known code matches only when typed in capitals ("3 PEN"), so everyday words
     * that happen to be ISO codes ("pen", "top", "all") stay part of the note.
     * A bare "$" resolves to [dollarDefault].
     */
    fun resolve(token: String, dollarDefault: String = "USD", extra: Map<String, String> = emptyMap()): String? {
        val raw = token.trim()
        val t = raw.lowercase()
        if (t == "$") return dollarDefault
        extra[t]?.let { return it }
        aliases[t]?.let { return it }
        return if (raw.length in 3..6 && raw == raw.uppercase() && raw.all { it.isLetter() } && isKnown(raw)) raw else null
    }

    /**
     * Currency search for pickers: matches code, name, symbol, alias or country. Exact code
     * and alias hits first, then code prefixes, then names/countries.
     */
    fun search(query: String, among: Collection<String> = allCodes + custom.keys): List<String> {
        val q = query.trim().lowercase()
        if (q.isEmpty()) return among.sorted()
        val aliasHit = aliases[q] ?: custom.values.firstOrNull { q in it.aliases }?.code
        fun score(code: String): Int? {
            val name = name(code).lowercase()
            return when {
                code.lowercase() == q -> 0
                code == aliasHit -> 1
                code.lowercase().startsWith(q) -> 2
                name.startsWith(q) || name.split(' ').any { it.startsWith(q) } -> 3
                symbol(code)?.lowercase() == q -> 4
                countriesByCode[code].orEmpty().any { it.lowercase().startsWith(q) } -> 5
                name.contains(q) -> 6
                countriesByCode[code].orEmpty().any { it.lowercase().contains(q) } -> 7
                else -> null
            }
        }
        return among.distinct().mapNotNull { c -> score(c)?.let { c to it } }
            .sortedWith(compareBy({ it.second }, { it.first })).map { it.first }
    }

    fun format(amount: BigDecimal, code: String): String {
        val scaled = amount.setScale(fractionDigits(code), RoundingMode.HALF_UP)
        val symbol = symbol(code)?.let { if (it.length >= 3 && it.all(Char::isLetter)) "$it " else it } ?: "$code "
        val sign = if (scaled.signum() < 0) "-" else ""
        val abs = String.format(java.util.Locale.US, "%,." + fractionDigits(code) + "f", scaled.abs())
        return "$sign$symbol$abs"
    }
}

/**
 * Exchange rates quoted against a single base: `rates[X]` is how many units of X one unit of
 * [base] buys (the format used by open.er-api.com and frankfurter).
 */
data class RateTable(val base: String, val rates: Map<String, Double>) {

    fun has(code: String) = code == base || rates.containsKey(code)

    /**
     * Adds manual rates ("1 PTS = 0.01 SGD") on top of the live table. A manual rate wins over
     * a live one; one whose reference currency has no rate is ignored.
     */
    fun withManual(manual: Collection<CustomCurrency>): RateTable {
        val extra = manual.mapNotNull { c ->
            val rate = c.rate?.takeIf { it.signum() > 0 } ?: return@mapNotNull null
            val ref = c.rateRef ?: return@mapNotNull null
            val perBaseRef = if (ref == base) 1.0 else rates[ref] ?: return@mapNotNull null
            // 1 code = rate ref  =>  units of code per base = (ref per base) / rate
            c.code to perBaseRef / rate.toDouble()
        }
        return if (extra.isEmpty()) this else copy(rates = rates + extra)
    }

    /** Multiplier that turns an amount in [from] into an amount in [to], or null if unknown. */
    fun rate(from: String, to: String): BigDecimal? {
        if (from == to) return BigDecimal.ONE
        val perBaseFrom = if (from == base) 1.0 else rates[from] ?: return null
        val perBaseTo = if (to == base) 1.0 else rates[to] ?: return null
        if (perBaseFrom == 0.0) return null
        return BigDecimal(perBaseTo).divide(BigDecimal(perBaseFrom), MathContext.DECIMAL64)
    }

    fun convert(amount: BigDecimal, from: String, to: String): BigDecimal? =
        rate(from, to)?.let { amount.multiply(it).setScale(4, RoundingMode.HALF_UP) }
}

/**
 * A currency the user added themselves: one the rate service doesn't cover, or something like
 * loyalty points. Its value comes from a manual rate: 1 [code] = [rate] [rateRef].
 */
data class CustomCurrency(
    val code: String,
    val name: String,
    val symbol: String? = null,
    val rate: BigDecimal? = null,
    val rateRef: String? = null,
    /** Extra words quick entry should read as this currency, lowercase ("pts", "points"). */
    val aliases: List<String> = emptyList(),
) {
    fun encode(): String = listOf(
        code, name, symbol.orEmpty(), rate?.toPlainString().orEmpty(), rateRef.orEmpty(), aliases.joinToString(","),
    ).joinToString("|") { it.replace("|", "/") }

    companion object {
        /** Codes: 3–6 capital letters, e.g. "PTS" or "KRISP". */
        val CODE = Regex("[A-Z]{3,6}")

        fun decode(raw: String): CustomCurrency? {
            val p = raw.split('|')
            if (p.size < 2 || !CODE.matches(p[0])) return null
            return CustomCurrency(
                code = p[0],
                name = p[1].ifBlank { p[0] },
                symbol = p.getOrNull(2)?.takeIf { it.isNotBlank() },
                rate = p.getOrNull(3)?.takeIf { it.isNotBlank() }?.toBigDecimalOrNull(),
                rateRef = p.getOrNull(4)?.takeIf { it.isNotBlank() },
                aliases = p.getOrNull(5).orEmpty().split(',').map { it.trim().lowercase() }.filter { it.isNotEmpty() },
            )
        }
    }
}

/*
    This file is part of Doppel.

    Doppel is free software: you can redistribute it and/or modify
    it under the terms of the GNU General Public License as published by
    the Free Software Foundation, either version 3 of the License, or
    (at your option) any later version.

    Doppel is distributed in the hope that it will be useful,
    but WITHOUT ANY WARRANTY; without even the implied warranty of
    MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
    GNU General Public License for more details.

    You should have received a copy of the GNU General Public License
    along with Doppel.  If not, see <http://www.gnu.org/licenses/>.

    Copyright 2026 akano12
 */

package eu.faircode.xlua

import android.content.Context
import java.io.InputStream
import java.text.Collator
import java.util.Locale

// The mobile operators the fake value Mobile operator offers (res/raw/operators.tsv, which says where they are from):
// their mobile country and network codes (MCC and MNC, the MNC with its leading zeros), the country (ISO 3166,
// lowercase like Android gives it), the carrier id and name Android resolves for its SIM (TelephonyManager.getSimCarrierId
// and getSimCarrierIdName, -1 and none for an unknown carrier), the carrier id of its codes alone
// (getCarrierIdFromSimMccMnc) and the name the SIM and the network give. The setting holds all of it, separated by tabs,
// which no name has (MCC, MNC, country, id, id of the codes, carrier name, name), so the scripts need no list of their
// own (see test_network, systemproperties_get, operator_tostring, intent_createfromparcel and
// configuration_createfromparcel). See OperatorPicker for its page.
internal object Operators {
    const val SETTING = "sim.operator"

    class Operator(
        val mcc: String, val mnc: String, val country: String, val carrierId: Int, val codesCarrierId: Int,
        val carrierName: String, val name: String
    ) {
        val value: String get() = listOf(mcc, mnc, country, carrierId, codesCarrierId, carrierName, name).joinToString("\t")

        // Like "Telekom.de (262 01)"
        val label: String get() = "$name ($mcc $mnc)"

        // With the codes also without the space between them
        private val text by lazy(LazyThreadSafetyMode.NONE) { Ui.Haystack(name, "$mcc $mnc", mcc + mnc) }

        fun matches(query: Ui.Query): Boolean = text.has(query)
    }

    class Country(val code: String, val name: String)

    // The operators of the file, in its order, and the English names of their countries
    class Table(val operators: List<Operator>, val names: Map<String, String>)

    @Volatile
    private var table: Table? = null

    // What the page offers: all operators, and their countries by their name in the language of the app
    class Choices(val operators: List<Operator>, val countries: List<Country>)

    @Volatile
    private var choices: Pair<Locale, Choices>? = null

    // The forms of the codes and the ids of a value, made once: each line of the file is checked with them
    private val MCC = Regex("\\d{3}")
    private val MNC = Regex("\\d{2,3}")
    private val COUNTRY = Regex("[a-z]{2}")
    private val ID = Regex("-?\\d{1,9}")

    fun table(context: Context): Table {
        table?.let { return it }
        val read = context.resources.openRawResource(R.raw.operators).use { read(it) }
        table = read
        return read
    }

    // The lines of the file, but its comments (#); a line which is not an operator is left out
    fun read(input: InputStream): Table {
        val operators = ArrayList<Operator>()
        val names = HashMap<String, String>()
        input.bufferedReader(Charsets.UTF_8).forEachLine { line ->
            if (line.startsWith("#")) return@forEachLine
            val parts = line.split('\t')
            if (parts.size != 8) return@forEachLine
            val operator = parse((parts.subList(0, 6) + parts[7]).joinToString("\t")) ?: return@forEachLine
            operators.add(operator)
            names.putIfAbsent(operator.country, parts[6])
        }
        return Table(operators, names)
    }

    // The choices when they were made for the language before, see load
    fun loaded(locale: Locale): Choices? = choices?.takeIf { it.first == locale }?.second

    // Once for each language; it reads more than a thousand lines, so not on the main thread
    fun load(context: Context, locale: Locale): Choices {
        loaded(locale)?.let { return it }
        val operators = table(context).operators
        val collator = Collator.getInstance(locale)
        val countries = operators.map { it.country }.distinct()
            .map { Country(it, countryName(context, it, locale)) }
            .sortedWith { a, b -> collator.compare(a.name, b.name) }
        val made = Choices(operators, countries)
        choices = Pair(locale, made)
        return made
    }

    // The name of the country in the language of the app; one Java has no name for, like ab of Abkhazia, has the one of
    // the file, which is read for such a one only: the values show the name of a country on the main thread
    fun countryName(context: Context, code: String, locale: Locale): String {
        val name = Locale.Builder().setRegion(code).build().getDisplayCountry(locale)
        if (name.isNotEmpty() && !name.equals(code, ignoreCase = true)) return name
        return table(context).names[code] ?: code.uppercase(Locale.ROOT)
    }

    // The operators of a country by name
    fun of(operators: List<Operator>, country: String): List<Operator> =
        operators.filter { it.country == country }.sortedBy { it.name.lowercase(Locale.ROOT) }

    // The operators for what is typed, a name or the codes; the names which start with it come first
    fun find(operators: List<Operator>, typed: String): List<Operator> {
        val text = typed.trim()
        val query = Ui.Query(text)
        return operators.filter { it.matches(query) }.sortedByDescending { it.name.startsWith(text, ignoreCase = true) }
    }

    // Like "Germany · Telekom.de (262 01)"
    fun label(context: Context, operator: Operator, locale: Locale): String =
        "${countryName(context, operator.country, locale)} · ${operator.label}"

    // An operator of a setting value, also one which is not in the list, like of a backup of a newer version; null for
    // a value which is not so, like of an unknown carrier with a carrier name, which no SIM has
    fun parse(value: String?): Operator? {
        val parts = value?.split('\t') ?: return null
        if (parts.size != 7) return null
        val (mcc, mnc, country, id, codesId) = parts
        val carrierName = parts[5]
        val name = parts[6]
        if (!mcc.matches(MCC) || !mnc.matches(MNC) || !country.matches(COUNTRY) ||
            !id.matches(ID) || !codesId.matches(ID) || (id == "-1") != carrierName.isEmpty() || name.isBlank()
        ) return null
        return Operator(mcc, mnc, country, id.toInt(), codesId.toInt(), carrierName, name)
    }
}

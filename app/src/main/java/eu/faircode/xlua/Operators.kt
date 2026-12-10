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
// lowercase like Android gives it), the carrier id of the carrier database of Android (TelephonyManager.getSimCarrierId,
// -1 for none) and the name the SIM and the network give. The setting holds all of it, MCC,MNC,country,id,name, so the
// scripts need no list of their own (see test_network, systemproperties_get, operator_tostring and
// intent_createfromparcel). The screen chooses a country and then one of its operators.
internal object Operators {
    const val SETTING = "sim.operator"

    class Operator(val mcc: String, val mnc: String, val country: String, val carrierId: Int, val name: String) {
        val value: String get() = "$mcc,$mnc,$country,$carrierId,$name"

        // Like "Telekom.de (262 01)"
        val label: String get() = "$name ($mcc $mnc)"
    }

    class Country(val code: String, val name: String)

    // The operators of the file, in its order, and the English names of their countries
    class Table(val operators: List<Operator>, val names: Map<String, String>)

    @Volatile
    private var table: Table? = null

    @Volatile
    private var countries: Pair<Locale, List<Country>>? = null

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
            if (parts.size != 6) return@forEachLine
            val operator = parse("${parts[0]},${parts[1]},${parts[2]},${parts[3]},${parts[5]}") ?: return@forEachLine
            operators.add(operator)
            names.putIfAbsent(operator.country, parts[4])
        }
        return Table(operators, names)
    }

    // The countries of the operators by their name in the language of the app, once for each language
    fun countries(context: Context, locale: Locale): List<Country> {
        countries?.let { if (it.first == locale) return it.second }
        val table = table(context)
        val collator = Collator.getInstance(locale)
        val list = table.operators.map { it.country }.distinct()
            .map { Country(it, countryName(table, it, locale)) }
            .sortedWith { a, b -> collator.compare(a.name, b.name) }
        countries = Pair(locale, list)
        return list
    }

    fun countryName(context: Context, code: String, locale: Locale): String = countryName(table(context), code, locale)

    // The name of the country in the language of the app; one Java has no name for, like ab of Abkhazia, has the one of
    // the file
    private fun countryName(table: Table, code: String, locale: Locale): String {
        val name = Locale("", code.uppercase(Locale.ROOT)).getDisplayCountry(locale)
        if (name.isNotEmpty() && !name.equals(code, ignoreCase = true)) return name
        return table.names[code] ?: code.uppercase(Locale.ROOT)
    }

    // The operators of a country by name
    fun of(context: Context, country: String): List<Operator> =
        table(context).operators.filter { it.country == country }.sortedBy { it.name.lowercase(Locale.ROOT) }

    // The operator a country starts with: of those Android has a carrier for, the one of the lowest codes, mostly the
    // first operator of the country, like Telekom.de (262 01) of Germany
    fun first(context: Context, country: String): Operator =
        table(context).operators.filter { it.country == country }
            .minWith(compareBy<Operator>({ it.carrierId == -1 }, { it.mcc }, { it.mnc.toInt() }))

    // Like "Germany · Telekom.de (262 01)"
    fun label(context: Context, operator: Operator, locale: Locale): String =
        "${countryName(context, operator.country, locale)} · ${operator.label}"

    // An operator of a setting value, also one which is not in the list, like of a backup of a newer version; null for
    // a value which is not MCC,MNC,country,id,name
    fun parse(value: String?): Operator? {
        val parts = value?.split(',', limit = 5) ?: return null
        if (parts.size != 5) return null
        val (mcc, mnc, country, id, name) = parts
        if (!mcc.matches(Regex("\\d{3}")) || !mnc.matches(Regex("\\d{2,3}")) ||
            !country.matches(Regex("[a-z]{2}")) || !id.matches(Regex("-?\\d{1,9}")) || name.isBlank()
        ) return null
        return Operator(mcc, mnc, country, id.toInt(), name)
    }
}

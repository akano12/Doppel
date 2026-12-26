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

import androidx.annotation.ArrayRes
import androidx.annotation.StringRes
import androidx.compose.ui.text.input.KeyboardType
import java.util.Locale
import kotlin.math.abs

// How a value is entered: typed, chosen from a short list, of which the first item is no value, which for an app means the
// value of all apps, or chosen on a page of its own, which the row opens, see ValuePicker.kt
internal enum class ValueKind(
    val options: List<String?> = emptyList(),
    @param:ArrayRes val labels: Int = 0,
    val picked: Boolean = false
) {
    TEXT,
    NUMBER,
    LOCATION(listOf(null, "set", "coarse"), R.array.location_types),
    CONTACTS(listOf(null, "1", "0"), R.array.contacts_types),
    TIMEZONE(picked = true),
    OPERATOR(picked = true);

    val typed: Boolean get() = this == TEXT || this == NUMBER
}

// A value of Fake values with everything special about it, so a new one is only an entry in ValueFields
internal class ValueField(
    val key: String,
    @param:StringRes val title: Int, // 0 for settings of custom definitions, which show the key
    val kind: ValueKind = ValueKind.TEXT,
    val builtin: String? = null, // Value used by the script when there is no setting
    val keyboard: KeyboardType = KeyboardType.Text,
    val rule: Int? = null, // Text which tells the form of the value when it is not valid
    val hint: Int? = null, // Text under the field
    val locationType: String? = null, // The location type which the script uses the value for, null when it is always used
    private val limit: (String) -> Int = { 0 },
    private val filter: (String) -> String = { it },
    private val check: (String) -> Boolean = { true }
) {
    // An identifier has a mode too, how it gets its value, see FakeIds
    val isId: Boolean = FakeIds.isId(key)

    // The length which the field takes for the text in it, 0 for no limit
    fun limitOf(text: String): Int = limit(text)

    // The characters and the length which the field takes, also of a paste
    fun filtered(text: String): String = filter(text)

    fun isValid(value: String): Boolean = try {
        check(value)
    } catch (_: NumberFormatException) {
        false
    }
}

internal data class FieldSection(@param:StringRes val title: Int, val fields: List<ValueField>)

// The values of Fake values and their rules
internal object ValueFields {
    // The longest value of an identifier, which its field takes, and which characters it takes; a value of another
    // form would tell the app it is fake. The serial number is that of the compatibility test of Android (CTS
    // BuildTest.SERIAL_NUMBER_PATTERN, 6 to 20 letters and digits), an IMEI that of 3GPP TS 23.003 (14 digits and a
    // Luhn check digit), a phone number that of ITU E.164 (up to 15 digits) and an email address that of RFC 5321
    // (254 characters, which are the 256 of a path without its angle brackets)
    private const val SERIAL_MAX = 20
    private const val ANDROID_ID_MAX = 16
    private const val IMEI_LENGTH = 15
    private const val MEID_LENGTH = 14
    private const val PHONE_MAX = 15
    private const val EMAIL_MAX = 254
    private const val DIGITS = "0123456789"
    private const val HEX = "0123456789abcdefABCDEF"

    private val SERIAL_RULE = Regex("[0-9A-Za-z]{6,$SERIAL_MAX}")
    private val IMEI_RULE = Regex("[0-9]{$IMEI_LENGTH}")
    private val MEID_RULE = Regex("[0-9A-Fa-f]{$MEID_LENGTH}")
    private val PHONE_RULE = Regex("\\+?[0-9]{1,$PHONE_MAX}")
    private val EMAIL_RULE = Regex("[^@\\s]+@[^@\\s]+")
    // Lowercase hexadecimal like Android gives, 16 digits, fewer for the id which a device updated from before
    // Android 8 keeps for the apps it had: Android made it with Long.toHexString, without leading zeros
    // (SettingsProvider.java at android-7.1.2_r1, and at android-9.0.0_r1 the step of settings version 136)
    private val ANDROID_ID_RULE = Regex("[0-9a-f]{1,$ANDROID_ID_MAX}")

    // Settings used by the scripts in assets, with their built-in defaults
    private val SECTIONS = listOf(
        FieldSection(
            R.string.title_values_identifiers, listOf(
                ValueField(
                    FakeIds.SERIAL, R.string.title_value_serial, builtin = "unknown", rule = R.string.rule_serial,
                    limit = { SERIAL_MAX },
                    filter = { text ->
                        text.filter { it in DIGITS || it in 'a'..'z' || it in 'A'..'Z' }.take(SERIAL_MAX).uppercase(Locale.ROOT)
                    },
                    check = { it.matches(SERIAL_RULE) }
                ),
                // Fixed without a value, the app gets one of its developer which stays, see FakeIds.getBootValues
                ValueField(
                    FakeIds.ANDROID_ID, R.string.title_value_android_id, rule = R.string.rule_android_id,
                    limit = { ANDROID_ID_MAX },
                    filter = { text -> text.filter { it in HEX }.take(ANDROID_ID_MAX).lowercase(Locale.ROOT) },
                    check = { it.matches(ANDROID_ID_RULE) }
                ),
                ValueField(
                    FakeIds.IMEI, R.string.title_value_imei, rule = R.string.rule_imei,
                    limit = { IMEI_LENGTH },
                    filter = { text -> text.filter { it in DIGITS }.take(IMEI_LENGTH) },
                    check = { it.matches(IMEI_RULE) && FakeIds.luhn(it.substring(0, IMEI_LENGTH - 1)) == it.last() - '0' }
                ),
                ValueField(
                    FakeIds.MEID, R.string.title_value_meid, rule = R.string.rule_meid,
                    limit = { MEID_LENGTH },
                    filter = { text -> text.filter { it in HEX }.take(MEID_LENGTH).uppercase(Locale.ROOT) },
                    check = { it.matches(MEID_RULE) }
                ),
                ValueField(
                    "value.phone_number", R.string.title_value_phone_number, keyboard = KeyboardType.Phone,
                    rule = R.string.rule_phone_number,
                    limit = { if (it.startsWith('+')) PHONE_MAX + 1 else PHONE_MAX },
                    // A plus sign only before the first digit, like E.164 writes it; a pasted number can start with a
                    // space or with the invisible mark of its direction
                    filter = { text ->
                        (if (text.firstOrNull { it == '+' || it in DIGITS } == '+') "+" else "") +
                                text.filter { it in DIGITS }.take(PHONE_MAX)
                    },
                    check = { it.matches(PHONE_RULE) }
                ),
                ValueField(
                    "value.email", R.string.title_value_email, builtin = "private@example.com",
                    keyboard = KeyboardType.Email, rule = R.string.rule_email,
                    limit = { EMAIL_MAX },
                    filter = { it.take(EMAIL_MAX) },
                    check = { it.length <= EMAIL_MAX && it.matches(EMAIL_RULE) }
                )
            )
        ),
        FieldSection(
            R.string.title_values_location, listOf(
                ValueField("location.type", R.string.title_values_location, ValueKind.LOCATION),
                // West and south are negative, which the keys of some keyboards leave out for a decimal without a sign
                ValueField(
                    "location.latitude", R.string.title_value_latitude, ValueKind.NUMBER, "0", KeyboardType.DecimalSigned,
                    locationType = "set", check = { abs(finite(it)) <= 90 }
                ),
                ValueField(
                    "location.longitude", R.string.title_value_longitude, ValueKind.NUMBER, "0", KeyboardType.DecimalSigned,
                    locationType = "set", check = { abs(finite(it)) <= 180 }
                ),
                ValueField(
                    "location.accuracy", R.string.title_value_accuracy, ValueKind.NUMBER, "10000", KeyboardType.Decimal,
                    locationType = "coarse", check = { finite(it) > 0 }
                )
            )
        ),
        FieldSection(
            R.string.section_region, listOf(
                ValueField(
                    TimeZones.SETTING, R.string.title_value_timezone, ValueKind.TIMEZONE, "UTC",
                    check = { it in TimeZones.ids }
                ),
                ValueField("value.locale", R.string.title_value_locale, builtin = "en-US", check = ::isLocales),
                ValueField(Operators.SETTING, R.string.title_value_operator, ValueKind.OPERATOR)
            )
        ),
        FieldSection(
            R.string.section_device, listOf(
                ValueField("features.keep", R.string.title_value_features, hint = R.string.title_value_features_hint),
                ValueField("contacts.starred", R.string.title_value_contacts, ValueKind.CONTACTS),
                ValueField(XParam.VISIBLE_PACKAGES, R.string.title_value_packages, hint = R.string.title_value_packages_hint)
            )
        )
    )

    private val BY_KEY = SECTIONS.flatMap { it.fields }.associateBy { it.key }

    // The field of a setting of the scripts in assets, null for one of a custom definition
    @JvmStatic
    fun of(key: String): ValueField? = BY_KEY[key]

    // The fields, with one for each setting of custom definitions
    fun sections(custom: Collection<String>): List<FieldSection> =
        if (custom.isEmpty()) SECTIONS
        else SECTIONS + FieldSection(R.string.title_values_custom, custom.map { ValueField(it, 0) })

    // Keyboards of languages like German and French type a decimal comma, which Java and the scripts (tonumber)
    // do not read, so numbers are saved with a decimal point, see ValueFieldsTest
    @JvmStatic
    fun decimal(value: String): String = value.replace(',', '.')

    // A number which is not Infinity or NaN, which toDouble takes, also as text, and which no location has
    private fun finite(value: String): Double {
        val number = value.toDouble()
        if (!number.isFinite())
            throw NumberFormatException(value)
        return number
    }

    // Tags of languages (BCP 47) without repeats, like locale.lua reads them
    private fun isLocales(value: String): Boolean {
        val tags = HashSet<String>()
        return value.split(',').all { tag ->
            val locale = Locale.forLanguageTag(tag.trim())
            locale.language.isNotEmpty() && tags.add(locale.toLanguageTag())
        }
    }
}

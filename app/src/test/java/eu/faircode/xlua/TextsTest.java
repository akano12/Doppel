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

package eu.faircode.xlua;

import org.junit.Test;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.xml.parsers.DocumentBuilderFactory;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

// What lint does not check in the texts: that the languages of the app, of its choice of language and of the store listing
// are the same, and that they say the same
public class TextsTest {
    private static final File STORE = new File("../fastlane/metadata/android");

    // The folders of the resources by the languages of the store listing
    private static Map<String, String> languages() {
        Map<String, String> result = new LinkedHashMap<>();
        result.put("en-US", "values");
        result.put("ar", "values-ar");
        result.put("de-DE", "values-de");
        result.put("es-ES", "values-es");
        result.put("fr-FR", "values-fr");
        result.put("pt-BR", "values-pt");
        result.put("ru-RU", "values-ru");
        result.put("zh-CN", "values-zh-rCN");
        return result;
    }

    @Test
    public void languagesAreTheSameEverywhere() throws Exception {
        Set<String> folders = new TreeSet<>();
        // values-ldrtl has the signs of all languages which are written from right to left
        for (File folder : new File("src/main/res").listFiles())
            if (new File(folder, "strings.xml").exists() && !folder.getName().equals("values-ldrtl"))
                folders.add(folder.getName());
        assertEquals(new TreeSet<>(languages().values()), folders);

        Set<String> store = new TreeSet<>();
        for (File folder : STORE.listFiles())
            store.add(folder.getName());
        assertEquals(new TreeSet<>(languages().keySet()), store);

        assertEquals(languages().size(), elements(new File("src/main/res/xml/locales_config.xml"), "locale").getLength());
    }

    // The restrictions are the second list of the description, in the order of the English one
    @Test
    public void storeListsTheGroupsOfTheApp() throws Exception {
        for (Map.Entry<String, String> language : languages().entrySet()) {
            Set<String> groups = new TreeSet<>();
            for (Map.Entry<String, String> text : texts(language.getValue()).entrySet())
                if (text.getKey().startsWith("group_") && !text.getKey().startsWith("group_desc_"))
                    groups.add(text.getValue());

            String description = new String(Files.readAllBytes(
                    new File(STORE, language.getKey() + "/full_description.txt").toPath()), StandardCharsets.UTF_8);
            Set<String> listed = new TreeSet<>();
            Matcher item = Pattern.compile("<li>(.*?)</li>").matcher(description.substring(description.lastIndexOf("<ul>")));
            while (item.find())
                listed.add(item.group(1));
            assertEquals(language.getKey(), groups, listed);
        }
    }

    // French has a space before these signs, which must not break, else a line starts with the sign
    @Test
    public void frenchSignsStayOnTheLineOfTheirWord() throws Exception {
        for (Map.Entry<String, String> text : texts("values-fr").entrySet())
            // Has the signs which are typed into the search
            if (!text.getKey().equals("title_search_signs"))
                assertFalse(text.toString(), Pattern.compile(" [:;?!»]|« ").matcher(text.getValue()).find());
    }

    // Zero is a dot in the digits of Arabic, so a dot beside a count reads as one more digit: 30 apps instead of 3
    @Test
    public void arabicHasNoDotBesideCounts() throws Exception {
        for (String folder : new String[]{"values-ar", "values-ldrtl"})
            for (Map.Entry<String, String> text : texts(folder).entrySet())
                assertFalse(text.toString(), text.getValue().contains("·"));
        assertTrue(texts("values-ldrtl").containsKey("title_part_separator"));
    }

    // The strings and the forms of the plurals, by name, without the escapes of the apostrophe
    private static Map<String, String> texts(String folder) throws Exception {
        File file = new File("src/main/res/" + folder + "/strings.xml");
        Map<String, String> result = new LinkedHashMap<>();
        for (String tag : new String[]{"string", "item"}) {
            NodeList elements = elements(file, tag);
            for (int i = 0; i < elements.getLength(); i++) {
                Element element = (Element) elements.item(i);
                String name = (tag.equals("string") ? element.getAttribute("name")
                        : ((Element) element.getParentNode()).getAttribute("name") + ":" + i);
                result.put(name, element.getTextContent().replace("\\'", "'"));
            }
        }
        return result;
    }

    private static NodeList elements(File file, String tag) throws Exception {
        return DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file).getElementsByTagName(tag);
    }
}

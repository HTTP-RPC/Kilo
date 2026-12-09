/*
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *    http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package org.httprpc.kilo.xml;

import org.httprpc.kilo.io.TemplateEncoder;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.w3c.dom.Document;

import javax.xml.parsers.DocumentBuilder;
import java.io.StringWriter;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

public class ElementAdapterTest {
    private DocumentBuilder documentBuilder;

    @BeforeEach
    public void setUp() {
        documentBuilder = ElementAdapter.newDocumentBuilder();
    }

    @Test
    @SuppressWarnings("unchecked")
    public void testElementAdapter() throws Exception {
        Document document;
        try (var inputStream = getClass().getResourceAsStream("test.xml")) {
            document = documentBuilder.parse(inputStream);
        }

        var elementAdapter = new ElementAdapter(document.getDocumentElement());

        assertTrue(elementAdapter.containsKey("@a"));
        assertFalse(elementAdapter.containsKey("@b"));

        assertEquals("A", elementAdapter.get("@a"));

        assertTrue(elementAdapter.containsKey("map"));

        var map = (Map<String, Object>)elementAdapter.get("map");

        assertTrue(map.containsKey("@b"));
        assertFalse(map.containsKey("@c"));

        assertEquals("B", map.get("@b"));
        assertEquals("two", map.get("b").toString());

        assertTrue(map.containsKey("list"));

        var list = (Map<String, Object>)map.get("list");

        assertEquals("C", list.get("@c"));

        assertTrue(list.containsKey("item*"));

        var items = (List<Object>)list.get("item*");

        assertEquals(3, items.size());

        var item1 = (Map<String, Object>)items.getFirst();

        assertEquals("1", item1.get("@d"));
        assertEquals("abc", item1.toString());

        var item2 = (Map<String, Object>)items.get(1);

        assertEquals("2", item2.get("@d"));
        assertEquals("déf", item2.toString());

        var item3 = (Map<String, Object>)items.get(2);

        assertEquals("3", item3.get("@d"));
        assertEquals("ghi", item3.toString());

        assertTrue(elementAdapter.containsKey("xyz*"));
        assertTrue(((List<Object>)elementAdapter.get("xyz*")).isEmpty());

        assertEquals(6, ((List<Object>)elementAdapter.get("*")).size());
    }

    @Test
    public void testTemplate() throws Exception {
        Document document;
        try (var inputStream = getClass().getResourceAsStream("test.xml")) {
            document = documentBuilder.parse(inputStream);
        }

        var templateEncoder = new TemplateEncoder(ElementAdapterTest.class, "test.txt");

        var writer = new StringWriter();

        templateEncoder.write(new ElementAdapter(document.getDocumentElement()), writer);

        assertEquals("1 abc\n2 déf\n3 ghi\n", writer.toString());
    }
}

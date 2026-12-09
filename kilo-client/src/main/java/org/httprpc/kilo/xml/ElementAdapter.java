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

import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;
import javax.xml.transform.OutputKeys;
import javax.xml.transform.Transformer;
import javax.xml.transform.TransformerConfigurationException;
import javax.xml.transform.TransformerFactory;
import java.util.AbstractList;
import java.util.AbstractMap;
import java.util.Map;
import java.util.Set;

/**
 * Provides read-only access to the contents of an XML DOM element via the
 * {@link Map} interface. Keys begining with "@" represent attributes. Keys
 * ending with "*" represent multiple sub-elements. All other keys represent
 * individual sub-elements.
 */
public class ElementAdapter extends AbstractMap<String, Object> {
    private static class NodeListAdapter extends AbstractList<ElementAdapter> {
        NodeList nodeList;

        NodeListAdapter(NodeList nodeList) {
            this.nodeList = nodeList;
        }

        @Override
        public ElementAdapter get(int i) {
            return new ElementAdapter((Element)nodeList.item(i));
        }

        @Override
        public int size() {
            return nodeList.getLength();
        }
    }

    private Element element;

    private static final String ATTRIBUTE_PREFIX = "@";
    private static final String LIST_SUFFIX = "*";

    private static final String XERCES_FEATURE_PREFIX = "http://apache.org/xml/features";

    /**
     * Constructs a new element adapter.
     *
     * @param element
     * The source element.
     */
    public ElementAdapter(Element element) {
        if (element == null) {
            throw new IllegalArgumentException();
        }

        this.element = element;
    }

    /**
     * Returns the source element.
     *
     * @return
     * The source element.
     */
    public Element getElement() {
        return element;
    }

    @Override
    public Object get(Object key) {
        if (key == null) {
            throw new IllegalArgumentException();
        }

        return get(key.toString());
    }

    private Object get(String key) {
        if (key.startsWith(ATTRIBUTE_PREFIX)) {
            var name = key.substring(ATTRIBUTE_PREFIX.length());

            return (element.hasAttribute(name)) ? element.getAttribute(name) : null;
        } else if (key.endsWith(LIST_SUFFIX)) {
            var name = (key.length() > 1) ? key.substring(0, key.length() - LIST_SUFFIX.length()) : key;

            return new NodeListAdapter(element.getElementsByTagName(name));
        } else {
            var nodeList = element.getElementsByTagName(key);

            return (nodeList.getLength() > 0) ? new ElementAdapter((Element)nodeList.item(0)) : null;
        }
    }

    @Override
    public boolean containsKey(Object key) {
        if (key == null) {
            throw new IllegalArgumentException();
        }

        return containsKey(key.toString());
    }

    private boolean containsKey(String key) {
        if (key.startsWith(ATTRIBUTE_PREFIX)) {
            return element.hasAttribute(key.substring(ATTRIBUTE_PREFIX.length()));
        } else {
            return key.endsWith(LIST_SUFFIX) || element.getElementsByTagName(key).getLength() > 0;
        }
    }

    @Override
    public Set<Entry<String, Object>> entrySet() {
        throw new UnsupportedOperationException();
    }

    @Override
    public String toString() {
        return element.getTextContent();
    }

    /**
     * Creates a new document builder.
     *
     * @return
     * A new document builder instance.
     */
    public static DocumentBuilder newDocumentBuilder() {
        var documentBuilderFactory = DocumentBuilderFactory.newInstance();

        documentBuilderFactory.setExpandEntityReferences(false);
        documentBuilderFactory.setIgnoringComments(true);

        DocumentBuilder documentBuilder;
        try {
            documentBuilderFactory.setFeature(String.format("%s/nonvalidating/load-dtd-grammar", XERCES_FEATURE_PREFIX), false);
            documentBuilderFactory.setFeature(String.format("%s/nonvalidating/load-external-dtd", XERCES_FEATURE_PREFIX), false);

            documentBuilder = documentBuilderFactory.newDocumentBuilder();
        } catch (ParserConfigurationException exception) {
            throw new RuntimeException(exception);
        }

        return documentBuilder;
    }

    /**
     * Creates a new transformer.
     *
     * @return
     * A new transformer instance.
     */
    public static Transformer newTransformer() {
        Transformer transformer;
        try {
            transformer = TransformerFactory.newInstance().newTransformer();
        } catch (TransformerConfigurationException exception) {
            throw new RuntimeException(exception);
        }

        transformer.setOutputProperty(OutputKeys.OMIT_XML_DECLARATION, "yes");

        return transformer;
    }
}

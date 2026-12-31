/* (c) 2026 Open Source Geospatial Foundation - all rights reserved
 * This code is licensed under the GPL 2.0 license, available at the root
 * application directory.
 */
package org.geoserver.wfs;

import java.io.IOException;
import java.io.StringReader;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.ParserConfigurationException;
import org.geoserver.ows.util.ResponseUtils;
import org.geoserver.platform.ServiceException;
import org.geotools.xml.XMLUtils;
import org.w3c.dom.Document;
import org.w3c.dom.NamedNodeMap;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;
import org.xml.sax.InputSource;
import org.xml.sax.SAXException;
import org.xml.sax.helpers.DefaultHandler;

/**
 * Replaces the <code>${name}</code> parameters of a stored query expression with the values found in a request, without
 * letting a value alter the structure of the query around it:
 *
 * <ul>
 *   <li>Inside a tag, that is, in an attribute, the value is always escaped.
 *   <li>Anywhere else a value can be XML, e.g. a <code>gml:Envelope</code>, as long as it is well-formed on its own and
 *       has no XInclude. Any other value is escaped, and used as text.
 * </ul>
 */
class StoredQueryTemplate {

    private static final String XINCLUDE_NAMESPACE = "http://www.w3.org/2001/XInclude";

    /**
     * Matches, in order: comments and CDATA sections, whose quotes and tags have no meaning, tags with their quoted
     * attributes, and parameters found outside of a tag
     */
    private static final Pattern MARKUP = Pattern.compile(
            "(?<opaque><!--.*?-->|<!\\[CDATA\\[.*?]]>)"
                    + "|(?<tag><[^!?](?:[^<>\"']++|\"[^\"]*+\"|'[^']*+')*+>)"
                    + "|(?<parameter>\\$\\{[^{}]+})",
            Pattern.DOTALL);

    private static final Pattern PARAMETER = Pattern.compile("\\$\\{([^{}]+)}");

    private final String template;

    StoredQueryTemplate(String template) {
        this.template = template;
    }

    /**
     * Replaces the parameters.
     *
     * @param parameters values by parameter name. Names are not case sensitive, as in KVP requests. Parameters of the
     *     template with no value are left as they are.
     */
    String expand(Map<String, String> parameters) {
        Map<String, String> values = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        values.putAll(parameters);

        Matcher matcher = MARKUP.matcher(template);
        StringBuilder result = new StringBuilder();
        while (matcher.find()) {
            // values are used as XML only in element content, not in tags, comments and CDATA sections
            boolean content = matcher.group("parameter") != null;
            String expanded = replaceParameters(matcher.group(), values, content);
            matcher.appendReplacement(result, Matcher.quoteReplacement(expanded));
        }
        matcher.appendTail(result);
        return result.toString();
    }

    private static String replaceParameters(String text, Map<String, String> values, boolean content) {
        return PARAMETER.matcher(text).replaceAll(match -> {
            String value = values.get(match.group(1));
            if (value == null) return Matcher.quoteReplacement(match.group());
            boolean raw = content && isSafeFragment(value);
            return Matcher.quoteReplacement(raw ? value : ResponseUtils.encodeXML(value));
        });
    }

    /**
     * Checks the value is well-formed XML content
     *
     * @throws ServiceException if it is, but contains an XInclude
     */
    private static boolean isSafeFragment(String value) {
        if (value.indexOf('<') < 0 && value.indexOf('&') < 0) return true;
        Document document;
        try {
            // not namespace aware, prefixes can be declared in the query. No DOCTYPE is possible inside of an element.
            DocumentBuilder builder = XMLUtils.newDocumentBuilder();
            builder.setErrorHandler(new DefaultHandler()); // do not print errors on the console
            document = builder.parse(new InputSource(new StringReader("<value>" + value + "</value>")));
        } catch (SAXException e) {
            return false;
        } catch (IOException | ParserConfigurationException e) {
            throw new ServiceException("Could not check the stored query parameters", e);
        }
        if (hasXInclude(document)) {
            throw new ServiceException(
                    "XInclude is not allowed in stored query parameters", ServiceException.INVALID_PARAMETER_VALUE);
        }
        return true;
    }

    private static boolean hasXInclude(Document document) {
        NodeList elements = document.getElementsByTagName("*");
        for (int i = 0; i < elements.getLength(); i++) {
            NamedNodeMap attributes = elements.item(i).getAttributes();
            for (int j = 0; j < attributes.getLength(); j++) {
                Node attribute = attributes.item(j);
                if (attribute.getNodeName().startsWith(XMLConstants.XMLNS_ATTRIBUTE)
                        && XINCLUDE_NAMESPACE.equals(attribute.getNodeValue().trim())) return true;
            }
        }
        return false;
    }
}

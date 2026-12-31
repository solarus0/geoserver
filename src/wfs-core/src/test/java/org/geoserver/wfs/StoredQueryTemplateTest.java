/* (c) 2026 Open Source Geospatial Foundation - all rights reserved
 * This code is licensed under the GPL 2.0 license, available at the root
 * application directory.
 */
package org.geoserver.wfs;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

import java.util.Map;
import org.geoserver.platform.ServiceException;
import org.junit.Test;

public class StoredQueryTemplateTest {

    private static String expand(String template, String value) {
        return new StoredQueryTemplate(template).expand(Map.of("ID", value));
    }

    @Test
    public void testAttributeIsEscaped() {
        assertEquals("<r rid = 'states.1'/>", expand("<r rid = '${ID}'/>", "states.1"));
        assertEquals("<r rid='x&apos;/&gt;&lt;a/&gt;'/>", expand("<r rid='${ID}'/>", "x'/><a/>"));
        // well-formed on its own, but still not allowed in an attribute
        assertEquals("<r a='>' b=\"&lt;a/&gt;\"/>", expand("<r a='>' b=\"${ID}\"/>", "<a/>"));
    }

    @Test
    public void testContentAllowsWellFormedXML() {
        String envelope = "<gml:Envelope srsName='EPSG:4326'><gml:lowerCorner>1 2</gml:lowerCorner></gml:Envelope>";
        assertEquals("<f>" + envelope + "</f>", expand("<f>${ID}</f>", envelope));
        assertEquals("<f>a &amp; b</f>", expand("<f>${ID}</f>", "a &amp; b"));
    }

    @Test
    public void testContentEscapesTheRest() {
        assertEquals("<f>*a &amp; b*</f>", expand("<f>*${ID}*</f>", "a & b"));
        assertEquals("<f>&lt;/f&gt;&lt;f&gt;</f>", expand("<f>${ID}</f>", "</f><f>"));
        assertEquals("<f>&lt;/value&gt;&lt;value&gt;</f>", expand("<f>${ID}</f>", "</value><value>"));
    }

    @Test
    public void testXIncludeIsRejected() {
        String include = "<a><x:include xmlns:x='http://www.w3.org/2001/XInclud&#101;' href='file:///tmp/a'/></a>";
        assertThrows(ServiceException.class, () -> expand("<f>${ID}</f>", include));
    }

    @Test
    public void testCommentsAndCData() {
        // the apostrophe does not open an attribute
        assertEquals("<!-- don't --><f><a/></f>", expand("<!-- don't --><f>${ID}</f>", "<a/>"));
        assertEquals("<![CDATA[]]&gt;&lt;a/&gt;]]>", expand("<![CDATA[${ID}]]>", "]]><a/>"));
        assertEquals("<!----&gt;&lt;a/&gt;-->", expand("<!--${ID}-->", "--><a/>"));
    }

    @Test
    public void testLongTag() {
        String padding = " ".repeat(100_000);
        assertEquals("<r" + padding + "a='&lt;'/>", expand("<r" + padding + "a='${ID}'/>", "<"));
    }

    @Test
    public void testParameterNames() {
        StoredQueryTemplate template = new StoredQueryTemplate("<f a='${Id}'>${ID} ${other} ${missing}</f>");
        // a value is not expanded again, even if it looks like a parameter
        assertEquals(
                "<f a='${other}'>${other} $1 ${missing}</f>", template.expand(Map.of("id", "${other}", "OTHER", "$1")));
    }
}

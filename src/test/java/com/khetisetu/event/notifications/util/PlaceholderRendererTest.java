package com.khetisetu.event.notifications.util;

import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class PlaceholderRendererTest {

    @Test
    void fillsPlaceholders() {
        String html = PlaceholderRenderer.renderHtml("Hello {{userName}}, {{equipmentName}} is booked",
                Map.of("userName", "Ramesh", "equipmentName", "John's Tractor"));

        assertEquals("Hello Ramesh, John&#39;s Tractor is booked", html);
    }

    @Test
    void allowsSpacesInsideBraces() {
        assertEquals("Hi Ramesh", PlaceholderRenderer.renderText("Hi {{ userName }}", Map.of("userName", "Ramesh")));
    }

    @Test
    void escapesHtmlInDoubleBraces() {
        String html = PlaceholderRenderer.renderHtml("<b>{{userName}}</b>",
                Map.of("userName", "<script>alert(1)</script>"));

        assertEquals("<b>&lt;script&gt;alert(1)&lt;/script&gt;</b>", html);
    }

    @Test
    void insertsTripleBracesAsIs() {
        String html = PlaceholderRenderer.renderHtml("<div>{{{content}}}</div>", Map.of("content", "<p>Hi</p>"));

        assertEquals("<div><p>Hi</p></div>", html);
    }

    @Test
    void renderTextDoesNotEscape() {
        assertEquals("Ram & Sons <tractor>",
                PlaceholderRenderer.renderText("{{name}}", Map.of("name", "Ram & Sons <tractor>")));
    }

    @Test
    void missingValueBecomesEmpty() {
        Map<String, String> values = new HashMap<>();
        values.put("nullValue", null);

        assertEquals("a  b  c", PlaceholderRenderer.renderText("a {{unknown}} b {{nullValue}} c", values));
    }

    @Test
    void findMissingListsNamesInOrderOfUse() {
        var missing = PlaceholderRenderer.findMissing("{{a}} {{b}} {{{c}}} {{a}}", Map.of("b", "x"));

        assertEquals(List.of("a", "c"), List.copyOf(missing));
    }

    @Test
    void valuesAreNotExpandedAgain() {
        String html = PlaceholderRenderer.renderHtml("{{userName}} / {{secret}}",
                Map.of("userName", "{{secret}}", "secret", "TOP"));

        assertEquals("{{secret}} / TOP", html);
    }

    @Test
    void dollarSignsAndBackslashesAreInsertedLiterally() {
        assertEquals("Price: $5 \\ ₹500",
                PlaceholderRenderer.renderText("Price: {{price}}", Map.of("price", "$5 \\ ₹500")));
    }

    @Test
    void nullOrEmptyTemplateGivesEmptyString() {
        assertEquals("", PlaceholderRenderer.renderHtml(null, Map.of()));
        assertEquals("", PlaceholderRenderer.renderText("", Map.of()));
    }

    @Test
    void nullValuesMapIsAllowed() {
        assertEquals("Hi ", PlaceholderRenderer.renderText("Hi {{name}}", null));
    }

    @Test
    void hasRawPlaceholderOnlyMatchesTripleBraces() {
        assertTrue(PlaceholderRenderer.hasRawPlaceholder("<div>{{{ content }}}</div>", "content"));
        assertFalse(PlaceholderRenderer.hasRawPlaceholder("<div>{{content}}</div>", "content"));
        assertFalse(PlaceholderRenderer.hasRawPlaceholder(null, "content"));
    }
}

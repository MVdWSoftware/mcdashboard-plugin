/*
 * Copyright (c) 2026 MVdW-Software
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package org.mcdashboard.dashboard;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** {@code detail:} on a tile: what the app opens when it is tapped. */
class DetailTest {
    private static Map<String, Object> map(Object... kv) {
        Map<String, Object> m = new LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 2) m.put((String) kv[i], kv[i + 1]);
        return m;
    }

    private static Dashboard dashboard(Object detail) {
        return Dashboard.fromMap("d", map("items", List.of(map("placeholder", "tps", "widget", "gauge", "detail", detail))));
    }

    @Test
    void autoIsAShorthandThatTheAppExpandsFromTheTileItself() {
        for (Object auto : new Object[]{"auto", " AUTO ", map("auto", true), map("auto", true, "title", "More")}) {
            Dashboard.Detail d = dashboard(auto).items().get(0).detail();
            assertTrue(d.auto(), String.valueOf(auto));
            assertTrue(d.items().isEmpty());
        }
        Map<String, Object> json = dashboard(map("auto", true, "title", "TPS")).toJson(List.of(), "en");
        @SuppressWarnings("unchecked")
        Map<String, Object> detail = (Map<String, Object>) ((Map<String, Object>) ((List<?>) json.get("items")).get(0)).get("detail");
        assertEquals(Map.of("title", "TPS", "auto", true), detail);
    }

    @Test
    void anInlineDetailHasItsOwnTilesAndTitle() {
        Dashboard dashboard = dashboard(map("title", Map.of("en", "Performance", "nl", "Prestaties"), "items", List.of(
                map("placeholder", "tps", "widget", "area", "title", "History", "column", 0, "row", 0, "width", 4, "height", 3),
                map("action", "gc", "widget", "button", "column", 0, "row", 3, "width", 2),
                map("widget", "text"), // no placeholder and no action: skipped
                "junk")));
        Dashboard.Detail d = dashboard.items().get(0).detail();
        assertFalse(d.auto());
        assertEquals(2, d.items().size());
        assertEquals("gc", d.items().get(1).action());
        @SuppressWarnings("unchecked")
        Map<String, Object> detail = (Map<String, Object>) ((Map<String, Object>) ((List<?>) dashboard.toJson(List.of("nl"), "en").get("items")).get(0)).get("detail");
        assertEquals("Prestaties", detail.get("title"));
        assertEquals(2, ((List<?>) detail.get("items")).size());
        assertTrue(dashboard.languages().containsAll(Set.of("en", "nl")));
    }

    @Test
    void aDetailNeverNestsHoldsAtMostTwelveTilesAndIsNotForActionTiles() {
        List<Object> many = new ArrayList<>();
        for (int i = 0; i < 20; i++) many.add(map("placeholder", "p" + i, "column", i % 4, "row", i / 4, "detail", "auto"));
        Dashboard.Detail d = dashboard(map("items", many)).items().get(0).detail();
        assertEquals(Dashboard.MAX_DETAIL_ITEMS, d.items().size());
        assertTrue(d.items().stream().allMatch(i -> i.detail() == null), "a detail inside a detail is dropped");
        Dashboard withAction = Dashboard.fromMap("d", map("items", List.of(map("action", "gc", "detail", "auto"))));
        assertNull(withAction.items().get(0).detail());
    }

    @Test
    void anythingElseOrAnEmptyDetailMeansNoDetail() {
        for (Object bad : new Object[]{"Yes!", 5, true, map(), map("items", List.of()), map("items", "text"), map("items", List.of("junk"))}) {
            assertNull(dashboard(bad).items().get(0).detail(), String.valueOf(bad));
        }
        assertNull(Dashboard.fromMap("d", map("items", List.of(map("placeholder", "tps")))).items().get(0).detail());
        assertFalse(((Map<?, ?>) ((List<?>) Dashboard.fromMap("d", map("items", List.of(map("placeholder", "tps")))).toJson(List.of(), "en").get("items")).get(0)).containsKey("detail"));
    }

    @Test
    void aDetailCanNameAnotherDashboardWhichTheServerFillsIn() {
        assertEquals("tps-detail", dashboard("tps-detail").items().get(0).detail().ref());
        Dashboard.Detail mapped = dashboard(map("dashboard", "tps-detail", "title", "More")).items().get(0).detail();
        assertEquals("tps-detail", mapped.ref());
        assertEquals("More", mapped.title().resolve(List.of(), "en"));
        assertNull(dashboard("Not A Dashboard Id").items().get(0).detail());
        assertNull(dashboard(map("dashboard", "../x")).items().get(0).detail());
        // not resolved (the dashboard is gone): the tile is sent without a detail
        @SuppressWarnings("unchecked")
        Map<String, Object> item = (Map<String, Object>) ((List<?>) dashboard("gone").toJson(List.of(), "en").get("items")).get(0);
        assertFalse(item.containsKey("detail"));
    }

    @Test
    void thePlayerCanReplaceOrDropADetail() {
        Dashboard.Item item = dashboard("auto").items().get(0);
        assertNull(item.withDetail(null).detail());
        assertTrue(item.withPlaceholders(List.of("a")).detail().auto());
    }

    @Test
    void theLayoutOfADetailIsCheckedLikeTheDashboards() {
        Dashboard good = dashboard(map("items", List.of(map("placeholder", "a", "column", 0, "width", 2), map("placeholder", "b", "column", 2, "width", 2))));
        assertTrue(good.layoutProblems().isEmpty());
        Dashboard bad = dashboard(map("items", List.of(map("placeholder", "a", "width", 2, "row", 0), map("placeholder", "b", "width", 2, "row", 0),
                map("placeholder", "c", "column", 3, "row", 5, "width", 2))));
        List<String> problems = bad.layoutProblems();
        assertEquals(2, problems.size(), problems.toString());
        assertTrue(problems.get(0).startsWith("the detail of tile 1: tiles 1 and 2 overlap"), problems.toString());
        assertTrue(problems.get(1).contains("tile 3 spans columns 4-5"), problems.toString());
    }
}

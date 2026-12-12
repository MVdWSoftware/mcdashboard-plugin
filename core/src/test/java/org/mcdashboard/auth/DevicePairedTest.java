/*
 * Copyright (c) 2026 MVdW-Software
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package org.mcdashboard.auth;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import org.junit.jupiter.api.Test;

class DevicePairedTest {
    @Test
    void aPlayerIsPairedWhileTheyHaveAtLeastOneDevice() throws Exception {
        var file = Files.createTempFile("devices", ".json");
        var store = new DeviceStore(file);
        assertFalse(store.isPaired("ABC"));
        assertFalse(store.isPaired(null));
        var a = store.add("abc", "Steve", "phone", 5).orElseThrow();
        var b = store.add("abc", "Steve", "tablet", 5).orElseThrow();
        assertTrue(store.isPaired("ABC"), "case is ignored");
        assertFalse(store.isPaired("other"));
        store.remove(a.id());
        assertTrue(store.isPaired("abc"), "one device is left");
        store.remove(b.id());
        assertFalse(store.isPaired("abc"));
    }

    @Test
    void pairedSurvivesARestart() throws Exception {
        var file = Files.createTempFile("devices", ".json");
        new DeviceStore(file).add("abc", "Steve", "phone", 5);
        assertTrue(new DeviceStore(file).isPaired("abc"));
    }
}

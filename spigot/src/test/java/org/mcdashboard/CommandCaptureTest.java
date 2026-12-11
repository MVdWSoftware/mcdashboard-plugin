/*
 * Copyright (c) 2026 MVdW-Software
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package org.mcdashboard;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.ArrayList;
import org.junit.jupiter.api.Test;

/**
 * Output capture is Paper-only and found by reflection. Against the Spigot API alone (as in this build) the method does
 * not exist, so the plugin must report "not captured" instead of failing to load or throwing.
 */
class CommandCaptureTest {
    @Test
    void withoutPaperTheOutputIsNotCapturedAndNothingThrows() {
        assertFalse(CommandCapture.supported());
        assertNull(CommandCapture.create(new ArrayList<>()));
    }
}

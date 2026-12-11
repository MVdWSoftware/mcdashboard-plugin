/*
 * Copyright (c) 2026 MVdW-Software
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package org.mcdashboard.nukkit;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class CapturingConsoleTest {
    @Test
    void whatACommandSaysIsCollectedWithoutColourCodes() {
        List<String> lines = new ArrayList<>();
        CapturingConsole console = new CapturingConsole(lines);
        console.sendMessage("§aThere are §f2§a players online");
        console.sendMessage("Steve, Alex");
        assertEquals(List.of("There are 2 players online", "Steve, Alex"), lines);
    }
}

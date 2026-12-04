// Author: dishanhai
package com.dishanhai.sh_better_ui.kernel.api.layout;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WorkspaceColumnsTest {
    @Test void columnsFitAndCountOneGapPerVisibleSidebar() {
        for (int width = 200; width < 2000; width++) {
            var columns = WorkspaceColumns.fit(width, 156, 136, 112, 376, 8);
            assertTrue(columns.content() >= Math.min(width, 376));
            assertTrue(columns.navigation() == 0 || columns.navigation() >= 112);
            assertTrue(columns.inspector() == 0 || columns.inspector() >= 112);
            assertEquals(width, columns.inspectorLeft() + columns.inspector());
        }
        assertEquals(new WorkspaceColumns(112, 376, 0, 8), WorkspaceColumns.fit(496, 156, 136, 112, 376, 8));
        assertEquals(new WorkspaceColumns(0, 488, 0, 8), WorkspaceColumns.fit(488, -156, 136, 112, 376, 8));
        assertEquals(new WorkspaceColumns(0, 500, 0, 8), WorkspaceColumns.fit(500, -156, -136, 112, 376, 8));
    }

    @Test void draggedDividerKeepsTheGrabPositionAndSnapsBeforeCommit() {
        assertEquals(157, WorkspaceColumns.resize(157, 1, 113, 249, 8));
        assertEquals(168, WorkspaceColumns.resize(157, 9, 113, 249, 8));
        assertEquals(113, WorkspaceColumns.resize(157, -200, 113, 249, 8));
        assertEquals(249, WorkspaceColumns.resize(157, 200, 113, 249, 8));
    }
}

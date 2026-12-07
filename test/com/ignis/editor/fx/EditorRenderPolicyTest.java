package com.ignis.editor.fx;

import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EditorRenderPolicyTest {

    @Test
    void configuresStableWindowsDefaultsOnlyWhenUnset() {
        Map<String, String> props = new HashMap<>();
        EditorRenderPolicy.configureStableGraphicsDefaults("Windows 11", props::get, props::put);
        assertEquals("false", props.get("sun.java2d.d3d"));
        assertEquals("sw", props.get("prism.order"));

        Map<String, String> overridden = new HashMap<>();
        overridden.put("prism.order", "d3d");
        overridden.put("sun.java2d.d3d", "true");
        EditorRenderPolicy.configureStableGraphicsDefaults("Windows 11", overridden::get, overridden::put);
        assertEquals("d3d", overridden.get("prism.order"));
        assertEquals("true", overridden.get("sun.java2d.d3d"));

        Map<String, String> linux = new HashMap<>();
        EditorRenderPolicy.configureStableGraphicsDefaults("Linux", linux::get, linux::put);
        assertTrue(linux.isEmpty());
    }

    @Test
    void pausesTimerWhenWindowHiddenOrIconifiedOrZeroSized() {
        long now = 10_000_000_000L;
        EditorRenderPolicy.PulseDecision hidden = EditorRenderPolicy.evaluatePulse(
                false, false, 800, 600, true, true, true, true, now, 0, now, now);
        assertFalse(hidden.shouldRenderNow());
        assertFalse(hidden.shouldKeepTimerRunning());

        EditorRenderPolicy.PulseDecision iconified = EditorRenderPolicy.evaluatePulse(
                true, true, 800, 600, true, true, true, false, now, 0, now, now);
        assertFalse(iconified.shouldRenderNow());
        assertFalse(iconified.shouldKeepTimerRunning());

        EditorRenderPolicy.PulseDecision zeroSize = EditorRenderPolicy.evaluatePulse(
                true, false, 0, 600, false, true, false, false, now, 0, now, now);
        assertFalse(zeroSize.shouldRenderNow());
        assertFalse(zeroSize.shouldKeepTimerRunning());
    }

    @Test
    void stopsTimerAfterIdleGracePeriodWhenCleanAndNotPreviewing() {
        long now = 10_000_000_000L;
        EditorRenderPolicy.PulseDecision dirty = EditorRenderPolicy.evaluatePulse(
                true, false, 800, 600, false, true, false, false, now, 0, 0, now);
        assertTrue(dirty.shouldRenderNow());
        assertTrue(dirty.shouldKeepTimerRunning());

        EditorRenderPolicy.PulseDecision coolingDown = EditorRenderPolicy.evaluatePulse(
                true, false, 800, 600, false, false, false, false,
                now, now - 50_000_000L, 0, now - 100_000_000L);
        assertFalse(coolingDown.shouldRenderNow());
        assertTrue(coolingDown.shouldKeepTimerRunning());

        EditorRenderPolicy.PulseDecision idle = EditorRenderPolicy.evaluatePulse(
                true, false, 800, 600, false, false, false, false,
                now, now - 500_000_000L, 0, now - EditorRenderPolicy.IDLE_STOP_NANOS);
        assertFalse(idle.shouldRenderNow());
        assertFalse(idle.shouldKeepTimerRunning());
    }

    @Test
    void keepsRunningForPlayingAndThrottledEditorPreview() {
        long now = 10_000_000_000L;
        EditorRenderPolicy.PulseDecision previewDue = EditorRenderPolicy.evaluatePulse(
                true, false, 800, 600, false, false, true, false,
                now, now - EditorRenderPolicy.PREVIEW_FRAME_NANOS, 0, 0);
        assertTrue(previewDue.shouldRenderNow());
        assertTrue(previewDue.shouldAdvanceEditorPreview());
        assertTrue(previewDue.shouldKeepTimerRunning());

        EditorRenderPolicy.PulseDecision previewSkipped = EditorRenderPolicy.evaluatePulse(
                true, false, 800, 600, false, false, true, false,
                now, now - 10_000_000L, 0, 0);
        assertFalse(previewSkipped.shouldRenderNow());
        assertFalse(previewSkipped.shouldAdvanceEditorPreview());
        assertTrue(previewSkipped.shouldKeepTimerRunning());

        EditorRenderPolicy.PulseDecision playingFrame = EditorRenderPolicy.evaluatePulse(
                true, false, 800, 600, true, false, false, false,
                now, now - EditorRenderPolicy.ACTIVE_FRAME_NANOS, 0, 0);
        assertTrue(playingFrame.shouldRenderNow());
        assertFalse(playingFrame.shouldAdvanceEditorPreview());
        assertTrue(playingFrame.shouldKeepTimerRunning());
    }
}

package com.ignis.core.ui;

import com.ignis.core.CanvasComponent;
import com.ignis.core.Game;
import com.ignis.core.GameObject;
import org.junit.jupiter.api.Test;

import java.awt.Canvas;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CanvasComponentKeyboardTest {

    @Test
    void canvasComponentRoutesTabShiftTabAndEnterAndRespectsVisibility() {
        GameObject host = new GameObject();
        CanvasComponent cc = new CanvasComponent();
        host.addComponent(cc);

        AtomicBoolean firstClicked = new AtomicBoolean(false);
        AtomicBoolean secondClicked = new AtomicBoolean(false);
        UIButton first = cc.addButton("First", 10, 10, () -> firstClicked.set(true));
        UIButton second = cc.addButton("Second", 10, 50, () -> secondClicked.set(true));

        Canvas src = new Canvas();
        KeyEvent tab = new KeyEvent(src, KeyEvent.KEY_PRESSED, System.currentTimeMillis(),
                0, KeyEvent.VK_TAB, KeyEvent.CHAR_UNDEFINED);
        KeyEvent shiftTab = new KeyEvent(src, KeyEvent.KEY_PRESSED, System.currentTimeMillis(),
                InputEvent.SHIFT_DOWN_MASK, KeyEvent.VK_TAB, KeyEvent.CHAR_UNDEFINED);
        KeyEvent enter = new KeyEvent(src, KeyEvent.KEY_PRESSED, System.currentTimeMillis(),
                0, KeyEvent.VK_ENTER, KeyEvent.CHAR_UNDEFINED);

        assertTrue(cc.processKeyPressed(tab));
        assertTrue(first.isFocused());
        assertTrue(cc.processKeyPressed(tab));
        assertTrue(second.isFocused());
        assertTrue(cc.processKeyPressed(shiftTab));
        assertTrue(first.isFocused());
        assertTrue(cc.processKeyPressed(enter));
        assertTrue(firstClicked.get());
        assertFalse(secondClicked.get());

        cc.setCanvasVisible(false);
        assertFalse(cc.processKeyPressed(enter));
    }

    @Test
    void gameStaticClassExposesRouteUiKeyMethods() throws NoSuchMethodException {
        assertTrue(Game.class.getMethod("routeUiKeyPressed", KeyEvent.class) != null);
        assertTrue(Game.class.getMethod("routeUiKeyTyped", KeyEvent.class) != null);
    }
}

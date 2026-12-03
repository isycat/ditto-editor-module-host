package moonshine.testagent;

import java.awt.AWTEvent;
import java.awt.GraphicsEnvironment;
import java.awt.Toolkit;
import java.awt.Window;
import java.awt.event.HierarchyEvent;

/**
 * Started before a test's own code, so no window a test opens shows on the screen or takes the focus of whoever uses
 * the machine. Where the test runs with moonshine's interface kit and off the screen (toolkit.offScreen), its
 * windows are cloaked as the kit cloaks an off-screen run's ([toolkit.ui.OffScreen.install]), so Windows still
 * composes what they draw; elsewhere each goes off every screen. Every window is set, as it gets its native window and
 * before it is shown, not to ask for the focus, so the system shows it without activating it. Headless runs open no
 * windows and are left as they are.
 */
public final class NoFocus {
    /** Off every screen, on both axes, as toolkit.ui.OffScreen.AT. */
    private static final int AWAY = -20000;

    private NoFocus() {
    }

    public static void premain(String arguments) {
        if (GraphicsEnvironment.isHeadless()) return;
        boolean cloaked = cloakWithTheKit();
        Toolkit.getDefaultToolkit().addAWTEventListener(event -> {
            if (!(event instanceof HierarchyEvent changed) || !(changed.getChanged() instanceof Window window)) return;
            if ((changed.getChangeFlags() & HierarchyEvent.DISPLAYABILITY_CHANGED) == 0 || !window.isDisplayable()) return;
            window.setAutoRequestFocus(false);
            if (!cloaked && (window.getX() > AWAY / 2 || window.getY() > AWAY / 2)) window.setLocation(AWAY, AWAY);
        }, AWTEvent.HIERARCHY_EVENT_MASK);
    }

    /** Whether the interface kit is there and the run is off the screen, so the kit cloaks every window it opens. */
    private static boolean cloakWithTheKit() {
        if (!"true".equals(System.getProperty("toolkit.offScreen"))) return false;
        try {
            Class<?> offScreen = Class.forName("toolkit.ui.OffScreen");
            Object instance = offScreen.getField("INSTANCE").get(null);
            offScreen.getMethod("install").invoke(instance);
            return true;
        } catch (ReflectiveOperationException absent) {
            return false;
        }
    }
}

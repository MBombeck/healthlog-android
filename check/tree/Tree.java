import com.android.uiautomator.core.Configurator;
import com.android.uiautomator.testrunner.UiAutomatorTestCase;

/** What `uiautomator dump` does, without waiting for a screen that rests: on Android 9 a blinking cursor is an event. */
public class Tree extends UiAutomatorTestCase {
    public void testTree() {
        Configurator.getInstance().setWaitForIdleTimeout(0);
        getUiDevice().dumpWindowHierarchy("tree.xml");
    }
}

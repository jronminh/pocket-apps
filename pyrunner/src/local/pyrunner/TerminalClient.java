package local.pyrunner;

import android.util.Log;
import android.view.KeyEvent;
import android.view.MotionEvent;

import com.termux.terminal.TerminalSession;
import com.termux.terminal.TerminalSessionClient;
import com.termux.view.TerminalViewClient;

/** The parts of the terminal callbacks that PyRunner leaves alone. */
interface TerminalClient extends TerminalViewClient, TerminalSessionClient {
    @Override default void onTitleChanged(TerminalSession session) {}
    @Override default void onBell(TerminalSession session) {}
    @Override default void onTerminalCursorStateChange(boolean state) {}
    @Override default Integer getTerminalCursorStyle() { return null; }

    @Override default boolean shouldBackButtonBeMappedToEscape() { return false; }
    @Override default boolean shouldEnforceCharBasedInput() { return true; }
    @Override default boolean shouldUseCtrlSpaceWorkaround() { return false; }
    @Override default void copyModeChanged(boolean copyMode) {}
    @Override default boolean onKeyUp(int keyCode, KeyEvent event) { return false; }
    @Override default boolean onLongPress(MotionEvent event) { return false; }
    @Override default boolean readAltKey() { return false; }
    @Override default boolean readShiftKey() { return false; }
    @Override default boolean readFnKey() { return false; }

    @Override default void logError(String tag, String message) { Log.e(tag, message); }
    @Override default void logWarn(String tag, String message) { Log.w(tag, message); }
    @Override default void logInfo(String tag, String message) { Log.i(tag, message); }
    @Override default void logDebug(String tag, String message) { Log.d(tag, message); }
    @Override default void logVerbose(String tag, String message) { Log.v(tag, message); }
    @Override default void logStackTraceWithMessage(String tag, String message, Exception e) { Log.e(tag, message, e); }
    @Override default void logStackTrace(String tag, Exception e) { Log.e(tag, "Terminal error", e); }
}

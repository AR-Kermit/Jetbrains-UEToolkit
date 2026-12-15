package com.uecpp.toolkit;

import com.intellij.DynamicBundle;
import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.PropertyKey;

/** Use the same locale as Rider's menus, independently of the system locale. */
public final class ToolkitBundle {
    private static final String NAME = "messages.UEToolkitBundle";
    private static final DynamicBundle BUNDLE = new DynamicBundle(ToolkitBundle.class, NAME);

    private ToolkitBundle() {}

    public static @NotNull @Nls String msg(@PropertyKey(resourceBundle = NAME) String key, Object... args) {
        return BUNDLE.getMessage(key, args);
    }
}

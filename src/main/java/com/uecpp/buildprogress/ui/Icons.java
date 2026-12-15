package com.uecpp.buildprogress.ui;

import com.intellij.openapi.util.IconLoader;

import javax.swing.Icon;

/** Icons shipped with the plugin (plain SVG, so they render on every platform and theme). */
public final class Icons {
    public static final Icon ERROR = IconLoader.findIcon("/icons/error.svg", Icons.class);
    public static final Icon WARNING = IconLoader.findIcon("/icons/warning.svg", Icons.class);

    public static final Icon ACTIONS = IconLoader.findIcon("/icons/actions.svg", Icons.class);

    public static final Icon LOG = IconLoader.findIcon("/icons/log.svg", Icons.class);
    public static final Icon SUCCESS = IconLoader.findIcon("/icons/check.svg", Icons.class);
    public static final Icon RUNNING = IconLoader.findIcon("/icons/running.svg", Icons.class);

    private Icons() {
    }
}

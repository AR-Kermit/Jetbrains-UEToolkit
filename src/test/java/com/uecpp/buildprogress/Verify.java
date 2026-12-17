package com.uecpp.buildprogress;

import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

import javax.xml.parsers.DocumentBuilderFactory;
import java.io.File;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Properties;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Static verifier for the packaged plugin: it runs against the real IDE jars, so a wrong SPI, a missing
 * no-arg constructor or a class that is not assignable to its extension point interface fails here
 * instead of failing inside Rider at startup.
 *
 * <p>Invoked by tools/build.py against the staged production classes and resources.</p>
 */
public final class Verify {
    private static final String TOOL_WINDOW_FACTORY = "com.intellij.openapi.wm.ToolWindowFactory";
    private static final String STATUS_BAR_FACTORY = "com.intellij.openapi.wm.StatusBarWidgetFactory";

    private static int checks;
    private static int failures;

    public static void main(String[] args) throws Exception {
        String pluginXml = null;
        String classesDir = null;
        String rider = null;
        for (int i = 0; i < args.length; i++) {
            if ("--plugin-xml".equals(args[i])) {
                pluginXml = args[++i];
            } else if ("--classes".equals(args[i])) {
                classesDir = args[++i];
            } else if ("--rider".equals(args[i])) {
                rider = args[++i];
            }
        }
        if (pluginXml == null || classesDir == null) {
            System.err.println("usage: Verify --plugin-xml <plugin.xml> --classes <dir> [--rider <rider install>]");
            System.exit(2);
        }

        Document document = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(new File(pluginXml));
        Element root = document.getDocumentElement();
        check("idea-plugin", "idea-plugin".equals(root.getTagName()));
        check("stable UE Toolkit plugin id", "com.arkermit.uetoolkit".equals(text(root, "id")));
        check("UI message bundle", "messages.UEToolkitBundle".equals(text(root, "resource-bundle")));
        Properties en = messages(classesDir, "");
        Properties zh = messages(classesDir, "_zh");
        check("same English and Chinese keys", !en.isEmpty() && en.keySet().equals(zh.keySet()));
        check("all UI texts translated", en.stringPropertyNames().stream().allMatch(key ->
                !en.getProperty(key).isBlank() && !zh.getProperty(key, "").isBlank()));
        var mismatches = en.stringPropertyNames().stream().filter(key ->
                !arguments(en.getProperty(key)).equals(arguments(zh.getProperty(key, "")))).toList();
        check("matching formatting arguments" + (mismatches.isEmpty() ? "" : " " + mismatches), mismatches.isEmpty());
        for (String kind : List.of("action", "group")) {
            for (Element element : descendants(root, kind)) {
                String key = kind + "." + element.getAttribute("id") + ".text";
                check("localized " + key, en.containsKey(key) && zh.containsKey(key));
            }
        }
        for (String tag : List.of("description", "change-notes")) {
            String plain = text(root, tag).replaceAll("<[^>]*>", " ").strip();
            Matcher chinese = Pattern.compile("\\p{IsHan}").matcher(plain);
            check(tag + " has English followed by Simplified Chinese", chinese.find()
                    && Pattern.compile("[A-Za-z]{3,}").matcher(plain.substring(0, chinese.start())).find());
            if (tag.equals("description")) {
                check("English Marketplace preview", plain.matches("(?s)^[A-Za-z][ -~]{39}.*"));
            }
        }
        check("since-build", !root.getElementsByTagName("idea-version").item(0).getAttributes()
                .getNamedItem("since-build").getNodeValue().isEmpty());

        List<String> dependencies = new ArrayList<>();
        NodeList depends = root.getElementsByTagName("depends");
        for (int i = 0; i < depends.getLength(); i++) {
            dependencies.add(depends.item(i).getTextContent().trim());
        }
        check("depends on platform", dependencies.contains("com.intellij.modules.platform"));
        check("depends on rider", dependencies.contains("com.intellij.modules.rider"));

        String toolWindowId = null;
        String allowlistId = null;
        String notificationId = null;
        String configurable = null;
        String toolWindowFactory = null;
        String statusBarFactory = null;
        String applicationService = null;
        String projectService = null;

        NodeList extensions = root.getElementsByTagName("extensions");
        for (int e = 0; e < extensions.getLength(); e++) {
            NodeList children = extensions.item(e).getChildNodes();
            for (int i = 0; i < children.getLength(); i++) {
                Node node = children.item(i);
                if (!(node instanceof Element)) {
                    continue;
                }
                Element element = (Element) node;
                String tag = element.getTagName();
                switch (tag) {
                    case "toolWindow":
                        toolWindowId = element.getAttribute("id");
                        toolWindowFactory = element.getAttribute("factoryClass");
                        check("tool window anchor", !element.getAttribute("anchor").isEmpty());
                        check("tool window icon", !element.getAttribute("icon").isEmpty());
                        break;
                    case "toolWindowAllowlist":
                        allowlistId = element.getAttribute("id");
                        break;
                    case "notificationGroup":
                        notificationId = element.getAttribute("id");
                        break;
                    case "projectConfigurable":
                        configurable = element.getAttribute("instance");
                        break;
                    case "statusBarWidgetFactory":
                        statusBarFactory = element.getAttribute("implementation");
                        break;
                    case "applicationService":
                        applicationService = element.getAttribute("serviceImplementation");
                        break;
                    case "projectService":
                        projectService = element.getAttribute("serviceImplementation");
                        break;
                    default:
                        break;
                }
            }
        }

        check("configurable present", configurable != null && !configurable.isEmpty());
        check("tool window factory present", toolWindowFactory != null && !toolWindowFactory.isEmpty());
        check("status bar factory present", statusBarFactory != null && !statusBarFactory.isEmpty());
        check("application service present", applicationService != null && !applicationService.isEmpty());
        check("project service present", projectService != null && !projectService.isEmpty());
        check("tool window allowlist", toolWindowId != null && toolWindowId.equals(allowlistId));

        // The tool window id and the notification group id are referenced by code, keep them in sync.
        Class<?> serviceClass = load(projectService, classesDir);
        check("TOOL_WINDOW_ID matches plugin.xml", toolWindowId.equals(stringConstant(serviceClass, "TOOL_WINDOW_ID")));
        check("NOTIFICATION_GROUP_ID matches plugin.xml",
                notificationId != null && notificationId.equals(stringConstant(serviceClass, "NOTIFICATION_GROUP_ID")));
        check("project service takes a Project",
                Modifier.isPublic(serviceClass.getConstructor(com.intellij.openapi.project.Project.class).getModifiers()));
        check("project service is a Disposable",
                com.intellij.openapi.Disposable.class.isAssignableFrom(serviceClass));

        Class<?> settingsClass = load(applicationService, classesDir);
        check("settings is a PersistentStateComponent",
                com.intellij.openapi.components.PersistentStateComponent.class.isAssignableFrom(settingsClass));
        newInstance(settingsClass, "settings service");

        Class<?> configurableClass = load(configurable, classesDir);
        check("configurable implements the EP interface",
                com.intellij.openapi.options.Configurable.class.isAssignableFrom(configurableClass));
        check("project configurable takes a Project",
                Modifier.isPublic(configurableClass.getConstructor(com.intellij.openapi.project.Project.class).getModifiers()));

        Class<?> toolWindowClass = load(toolWindowFactory, classesDir);
        check("tool window factory implements the EP interface",
                load(TOOL_WINDOW_FACTORY, null).isAssignableFrom(toolWindowClass));
        newInstance(toolWindowClass, "tool window factory");

        Class<?> statusBarClass = load(statusBarFactory, classesDir);
        check("status bar factory implements the EP interface",
                load(STATUS_BAR_FACTORY, null).isAssignableFrom(statusBarClass));
        Object statusBar = newInstance(statusBarClass, "status bar factory");
        check("status bar factory has an id",
                !((com.intellij.openapi.wm.StatusBarWidgetFactory) statusBar).getId().isEmpty());

        check("production descriptor has no test listener",
                !containsText(java.nio.file.Path.of(pluginXml), "UEBuildSelfTest"));
        for (String logo : List.of("pluginIcon.svg", "pluginIcon_dark.svg")) {
            File file = new File(classesDir, "META-INF/" + logo);
            check("logo present in META-INF: " + logo, file.isFile());
            Element svg = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file).getDocumentElement();
            check("40x40 SVG: " + logo, svg.getTagName().equals("svg")
                    && svg.getAttribute("width").equals("40") && svg.getAttribute("height").equals("40"));
        }
        check("plugin version set", !text(root, "version").isEmpty());

        Node startup = root.getElementsByTagName("postStartupActivity").item(0);
        check("postStartupActivity declared", startup instanceof Element);
        if (startup instanceof Element) {
            String startupClass = ((Element) startup).getAttribute("implementation");
            check("startup activity class set", !startupClass.isEmpty());
            if (!startupClass.isEmpty()) {
                Class<?> activity = load(startupClass, classesDir);
                check("startup activity implements ProjectActivity",
                        com.intellij.openapi.startup.ProjectActivity.class.isAssignableFrom(activity));
                newInstance(activity, "startup activity");
            }
        }
        check("log watcher path helper is static",
                java.lang.reflect.Modifier.isStatic(serviceClass.getMethod("unrealBuildToolLogPath").getModifiers()));
        System.out.println("info compiler log on this machine: "
                + serviceClass.getMethod("unrealBuildToolLogPath").invoke(null));

        Element actionsSection = directChild(root, "actions");
        check("<actions> is a direct child of idea-plugin", actionsSection != null);
        List<String> actionIds = new ArrayList<>();
        Set<String> declaredIds = new LinkedHashSet<>();
        Set<String> contributedGroups = new LinkedHashSet<>();
        Set<String> relativeTargets = new LinkedHashSet<>();
        Set<String> referenced = new LinkedHashSet<>();
        if (actionsSection != null) {
            for (Element action : descendants(actionsSection, "action")) {
                String id = action.getAttribute("id").trim();
                String actionClass = action.getAttribute("class").trim();
                actionIds.add(id);
                check("action id set: " + id, !id.isEmpty());
                check("action id unique: " + id, declaredIds.add(id));
                check("action class set: " + id, !actionClass.isEmpty());
                if (!id.isEmpty() && !actionClass.isEmpty()) {
                    Class<?> type = load(actionClass, classesDir);
                    check("action is an AnAction: " + id,
                            com.intellij.openapi.actionSystem.AnAction.class.isAssignableFrom(type));
                    newInstance(type, "action " + id);
                    check("action pins an update thread: " + id,
                            type.getMethod("getActionUpdateThread").getDeclaringClass() !=
                                    com.intellij.openapi.actionSystem.AnAction.class);
                }
            }
            for (Element group : descendants(actionsSection, "group")) {
                String id = group.getAttribute("id").trim();
                String groupClass = group.getAttribute("class").trim();
                check("group id set: " + id, !id.isEmpty());
                check("group id unique: " + id, declaredIds.add(id));
                if (!id.isEmpty() && !groupClass.isEmpty()) {
                    Class<?> type = load(groupClass, classesDir);
                    check("group is an ActionGroup: " + id,
                            com.intellij.openapi.actionSystem.ActionGroup.class.isAssignableFrom(type));
                    newInstance(type, "group " + id);
                }
            }
            for (Element toGroup : descendants(actionsSection, "add-to-group")) {
                String groupId = toGroup.getAttribute("group-id").trim();
                String relative = toGroup.getAttribute("relative-to-action").trim();
                contributedGroups.add(groupId);
                if (!relative.isEmpty()) {
                    relativeTargets.add(relative);
                }
            }
            for (Element reference : descendants(actionsSection, "reference")) {
                referenced.add(reference.getAttribute("ref").trim());
            }
        }
        check("header group is declared", declaredIds.contains("UEBuildProgress.ToolBar"));
        check("compact action removed", !declaredIds.contains("UEBuildProgress.ToggleCompact"));
        for (String own : new String[]{"UEBuildProgress.Support", "UEBuildProgress.Settings",
                "UEBuildProgress.ToggleActionsView", "UEBuildProgress.ToggleProblemsView", "UEBuildProgress.ToggleLogView"}) {
            check("header action is declared: " + own, actionIds.contains(own));
        }
        // The buttons belong to the header of the tool window, not to the IDE main toolbar.
        for (String forbidden : new String[]{"MainToolBar", "MainToolbarLeft", "MainToolbarCenter",
                "MainToolbarRight"}) {
            check("no contribution to the IDE main toolbar: " + forbidden, !contributedGroups.contains(forbidden));
        }
        // The buttons are the tool window's tab actions: the factory must hand them to the platform, which paints
        // them in the title bar of the page.
        java.nio.file.Path factoryClass = java.nio.file.Paths.get(classesDir, "com", "uecpp", "buildprogress", "ui",
                "UEBuildToolWindowFactory.class");
        check("tool window factory installs the tab actions",
                containsText(factoryClass, "UEBuildHeaderActions") && containsText(factoryClass, "setTabActions"));
        Set<String> ideIds = ideActionIds(rider);
        check("IDE action ids available for validation", !ideIds.isEmpty());
        for (String target : contributedGroups) {
            check("toolbar group exists in the IDE: " + target,
                    target.isEmpty() || ideIds.contains(target) || declaredIds.contains(target));
        }
        for (String target : relativeTargets) {
            check("anchor action exists in the IDE: " + target,
                    ideIds.contains(target) || declaredIds.contains(target));
        }
        for (String target : referenced) {
            check("referenced IDE action exists: " + target,
                    !target.isEmpty() && (ideIds.contains(target) || declaredIds.contains(target)));
        }
        check("parser reports stopped builds as cancelled", parserCancels(classesDir));
        check("no backup actions or playback classes", !declaredIds.contains("UEBuildProgress.ToggleHistoryView")
                && !java.nio.file.Files.exists(java.nio.file.Path.of(classesDir, "com/uecpp/buildprogress/core/BuildHistory.class")));
        check("stop detection asks the rider build host",
                containsText(java.nio.file.Path.of(classesDir,
                        "com/uecpp/buildprogress/UEBuildProgressService.class"), "RiderBuildState"));
        check("no process table sniffing is left",
                !java.nio.file.Files.exists(java.nio.file.Path.of(classesDir,
                        "com/uecpp/buildprogress/core/UbtProcessProbe.class")));

        System.out.println();
        System.out.println(failures == 0
                ? "VERIFY OK (" + checks + " checks)"
                : "VERIFY FAILED (" + failures + " of " + checks + " checks)");
        System.exit(failures == 0 ? 0 : 1);
    }

    private static Properties messages(String classesDir, String suffix) throws java.io.IOException {
        var file = java.nio.file.Path.of(classesDir, "messages", "UEToolkitBundle" + suffix + ".properties");
        Properties properties = new Properties();
        try (var reader = java.nio.file.Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            properties.load(reader);
        }
        return properties;
    }

    private static Set<String> arguments(String pattern) {
        new java.text.MessageFormat(pattern, java.util.Locale.ROOT);
        Matcher m = Pattern.compile("\\{(\\d+)[,}]").matcher(pattern);
        Set<String> result = new HashSet<>();
        while (m.find()) result.add(m.group(1));
        return result;
    }

    private static Element directChild(Element parent, String tag) {
        for (Node child = parent.getFirstChild(); child != null; child = child.getNextSibling()) {
            if (child instanceof Element && tag.equals(((Element) child).getTagName())) {
                return (Element) child;
            }
        }
        return null;
    }

    private static List<Element> descendants(Element parent, String tag) {
        List<Element> result = new ArrayList<>();
        NodeList list = parent.getElementsByTagName(tag);
        for (int i = 0; i < list.getLength(); i++) {
            result.add((Element) list.item(i));
        }
        return result;
    }

    /**
     * Every action and group id declared by the IDE itself (platform jars plus bundled plugins), read
     * straight from the installed distribution: a typo in group-id or relative-to-action silently does
     * nothing at runtime, so it has to fail the build instead.
     */
    private static Set<String> ideActionIds(String rider) {
        Set<String> ids = new HashSet<>();
        if (rider == null || rider.isEmpty()) {
            return ids;
        }
        List<File> jars = new ArrayList<>();
        addJars(new File(rider, "lib"), jars);
        File[] plugins = new File(rider, "plugins").listFiles();
        if (plugins != null) {
            for (File plugin : plugins) {
                addJars(new File(plugin, "lib"), jars);
            }
        }
        Pattern[] patterns = {
                Pattern.compile("<group\\s+id=\"([^\"]+)\""),
                Pattern.compile("<action\\s+id=\"([^\"]+)\""),
                Pattern.compile("<reference\\s+ref=\"([^\"]+)\""),
        };
        for (File jar : jars) {
            try (ZipFile zip = new ZipFile(jar)) {
                for (Enumeration<? extends ZipEntry> entries = zip.entries(); entries.hasMoreElements(); ) {
                    ZipEntry entry = entries.nextElement();
                    if (!entry.getName().endsWith(".xml") || entry.getSize() > 4_000_000L) {
                        continue;
                    }
                    String data;
                    try (java.io.InputStream stream = zip.getInputStream(entry)) {
                        data = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
                    } catch (Exception unreadable) {
                        continue;
                    }
                    if (!data.contains("id=\"")) {
                        continue;
                    }
                    for (Pattern pattern : patterns) {
                        Matcher matcher = pattern.matcher(data);
                        while (matcher.find()) {
                            ids.add(matcher.group(1));
                        }
                    }
                }
            } catch (Exception ignored) {
                // not a readable archive
            }
        }
        return ids;
    }

    private static void addJars(File directory, List<File> jars) {
        File[] files = directory.listFiles();
        if (files == null) {
            return;
        }
        for (File file : files) {
            if (file.isFile() && file.getName().endsWith(".jar")) {
                jars.add(file);
            }
        }
    }

    private static Class<?> load(String name, String classesDir) throws Exception {
        if (name == null || name.isEmpty()) {
            throw new IllegalStateException("missing class name in plugin.xml");
        }
        if (classesDir != null) {
            File file = new File(classesDir, name.replace('.', '/') + ".class");
            check("class file exists: " + name, file.isFile());
        }
        return Class.forName(name, true, Verify.class.getClassLoader());
    }

    private static Object newInstance(Class<?> type, String what) throws Exception {
        Constructor<?> constructor = type.getDeclaredConstructor();
        Object instance = constructor.newInstance();
        check(what + " is instantiable", instance != null);
        return instance;
    }

    private static String stringConstant(Class<?> type, String field) throws Exception {
        Field declared = type.getField(field);
        return (String) declared.get(null);
    }

    private static String text(Element root, String tag) {
        NodeList list = root.getElementsByTagName(tag);
        return list.getLength() == 0 ? "" : list.item(0).getTextContent().trim();
    }

    /** True when the class file mentions the text, i.e. the code calls that method or uses that constant. */
    private static boolean containsText(java.nio.file.Path file, String text) {
        try {
            return new String(java.nio.file.Files.readAllBytes(file), StandardCharsets.ISO_8859_1).contains(text);
        } catch (java.io.IOException e) {
            return false;
        }
    }

    /**
     * A stopped build has to end in its own phase instead of looking like a failure: the parser is driven through
     * begin/stopped and the phase name is compared. Reflection is used because the verifier has no build-time
     * dependency on the plugin sources.
     */
    private static boolean parserCancels(String classesDir) {
        try {
            Class<?> parser = load("com.uecpp.buildprogress.core.UbtOutputParser", classesDir);
            Constructor<?> constructor = parser.getDeclaredConstructor();
            constructor.setAccessible(true);
            Object instance = constructor.newInstance();
            parser.getMethod("begin", String.class, String.class, long.class).invoke(instance, "selftest", "", 1_000L);
            parser.getMethod("stopped", String.class, long.class).invoke(instance, "build cancelled", 2_000L);
            Object phase = parser.getMethod("getPhase").invoke(instance);
            return phase != null && "CANCELLED".equals(phase.toString());
        } catch (Exception e) {
            return false;
        }
    }

    private static void check(String what, boolean condition) {
        checks++;
        if (!condition) {
            failures++;
            System.out.println("FAIL " + what);
        } else {
            System.out.println("ok   " + what);
        }
    }
}

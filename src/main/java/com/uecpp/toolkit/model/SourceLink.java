package com.uecpp.toolkit.model;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/** Offsets include the optional MSVC or clang location, but exclude surrounding quotes. */
public record SourceLink(int start, int end, String file, int line, int column) {
    private static final Pattern PATH = Pattern.compile(
            "(?i)(?<![\\w/\\\\])((?:[a-z]:[/\\\\]|\\\\\\\\|(?:\\.\\.?[/\\\\])+|(?:Source|Plugins|Engine|Config|Content|Intermediate|Saved)[/\\\\])"
            + "[^\\r\\n<>:\"|?*]+?\\.(?:cpp|cxx|cc|c|h|hpp|inl|ipp|ixx|cs|csproj|sln|uproject|uplugin|uasset|umap|ini|json|xml|txt|log|bat|usf|ush|dll|lib|exe|pdb|pak|utoc|ucas|obj|rsp))"
            + "(?![\\w./\\\\])(?:\\((\\d{1,9})(?:,\\s*(\\d{1,9}))?\\)|:(\\d{1,9})(?::(\\d{1,9}))?|:line\\s+(\\d{1,9}))?");

    public static List<SourceLink> find(String text) {
        if (text.indexOf('\\') < 0 && text.indexOf('/') < 0) return List.of();
        var links = new ArrayList<SourceLink>();
        var m = PATH.matcher(text);
        while (m.find()) {
            int line = m.start(2) >= 0 ? 2 : m.start(4) >= 0 ? 4 : 6;
            links.add(new SourceLink(m.start(), m.end(), m.group(1),
                    m.start(line) < 0 ? 1 : Integer.parseInt(m.group(line)),
                    line == 6 || m.start(line + 1) < 0 ? 1 : Integer.parseInt(m.group(line + 1))));
        }
        return links;
    }
}

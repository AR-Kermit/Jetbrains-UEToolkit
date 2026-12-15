#!/usr/bin/env python3
"""Static validation of extension point usage against the installed IDE.

For every extension the plugin declares, locate the extension point declaration inside the IDE's own
plugin descriptors and print the interface or bean class it is bound to. This catches unknown extension
points and renamed ones without starting the IDE.
"""

import os
import re
import sys
import zipfile
import xml.etree.ElementTree as ET

from project import PLUGIN_XML, find_rider, ide_jars

REGISTERED = re.compile(r"<extensionPoint\b([^>]*)>")


def read_descriptors(jars):
    documents = []
    for jar in jars:
        try:
            archive = zipfile.ZipFile(jar)
        except Exception:
            continue
        for name in archive.namelist():
            if not name.endswith(".xml"):
                continue
            try:
                data = archive.read(name).decode("utf-8", "replace")
            except Exception:
                continue
            if "<extensionPoint" in data:
                documents.append((jar, data))
    return documents


ATTRIBUTE = re.compile(r'([A-Za-z0-9_:-]+)\s*=\s*"([^"]*)"')


def collect(documents):
    """Regex based: several IDE descriptors are not strictly parseable as XML."""
    points = {}
    for jar, data in documents:
        for tag in REGISTERED.findall(data):
            attributes = dict(ATTRIBUTE.findall(tag))
            name = attributes.get("name")
            namespace = (attributes.get("namespace") or "com.intellij").strip()
            qualified = attributes.get("qualifiedName")
            if qualified:
                # platform descriptors declare the fully qualified name directly
                namespace, _, name = qualified.rpartition(".")
            if not name:
                continue
            points.setdefault((namespace.strip(), name.strip()), []).append((jar, attributes))
    return points


def main():
    rider = find_rider(sys.argv[1] if len(sys.argv) > 1 else None)
    documents = read_descriptors(ide_jars(rider))
    points = collect(documents)
    print("IDE descriptors scanned: %d, extension points found: %d" % (len(documents), len(points)))
    print()

    plugin = ET.parse(PLUGIN_XML).getroot()
    failures = 0
    for extensions in plugin.iter("extensions"):
        namespace = extensions.get("defaultExtensionNs") or "com.intellij"
        for element in list(extensions):
            key = (namespace, element.tag)
            found = points.get(key)
            if not found:
                print("MISSING  %s:%s" % key)
                failures += 1
                continue
            jar, attributes = found[0]
            bound = attributes.get("interface") or attributes.get("beanClass") or "?"
            print("ok       %-28s -> %-62s (%s)" % (element.tag, bound, os.path.basename(jar)))
            used = [name for name in element.attrib]
            print("         attributes used: %s" % ", ".join(used))
            required = [name.strip() for name in (attributes.get("required") or "").split(",") if name.strip()]
            missing = [name for name in required if name not in used]
            if missing:
                print("         MISSING REQUIRED ATTRS: %s" % ", ".join(missing))
                failures += 1

    print()
    print("EP CHECK OK" if failures == 0 else "EP CHECK FAILED (%d problems)" % failures)
    return 0 if failures == 0 else 1


if __name__ == "__main__":
    sys.exit(main())

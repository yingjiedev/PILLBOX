"""Install a previous APK, create a synthetic board and record, then upgrade in place.

Only use the disposable CI emulator. The caller verifies APK signatures and versions.
No adb root, run-as, database copying, personal data or app reset is used.
"""
import argparse
import re
import subprocess
import time
import xml.etree.ElementTree as ET

PACKAGE = "com.pillbox.app"


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("adb")
    parser.add_argument("previous")
    parser.add_argument("candidate")
    parser.add_argument("--previous-code", required=True, type=int)
    parser.add_argument("--candidate-code", required=True, type=int)
    args = parser.parse_args()

    def adb(*cmd, timeout=60):
        return subprocess.check_output([args.adb, *cmd], text=True, timeout=timeout)

    def shell(*cmd, timeout=60):
        return adb("shell", *cmd, timeout=timeout)

    def package_state(code):
        output = shell("dumpsys", "package", PACKAGE)
        found = re.search(r"\bversionCode=(\d+)", output)
        stamp = re.search(r"\bfirstInstallTime=(.+)", output)
        assert found and int(found.group(1)) == code and stamp, output[-3000:]
        return stamp.group(1).strip()

    def launch():
        shell("am", "start", "-W", "-n", PACKAGE + "/.MainActivity")

    def find(label):
        last = ""
        for _ in range(12):
            try:
                shell("uiautomator", "dump", "/sdcard/pillbox-upgrade.xml", timeout=12)
                xml = shell("cat", "/sdcard/pillbox-upgrade.xml")
                root = ET.fromstring(xml)
                last = [node.attrib.get("text") or node.attrib.get("content-desc")
                        for node in root.iter("node") if node.attrib.get("package") == PACKAGE]
                for node in root.iter("node"):
                    a = node.attrib
                    if a.get("package") != PACKAGE or label not in (a.get("text"), a.get("content-desc")):
                        continue
                    match = re.fullmatch(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]", a.get("bounds", ""))
                    if match:
                        x1, y1, x2, y2 = map(int, match.groups())
                        if x2 > x1 and y2 > y1:
                            return (x1 + x2) // 2, (y1 + y2) // 2
            except (subprocess.SubprocessError, ET.ParseError):
                pass
            time.sleep(1)
        raise AssertionError(f"Missing {label!r} in synthetic emulator UI: {last}")

    def click(label):
        x, y = find(label)
        shell("input", "tap", str(x), str(y))
        print("Clicked", label, flush=True)

    assert "Success" in adb("install", args.previous), "Previous APK install failed"
    first = package_state(args.previous_code)
    launch()
    click("创建药板")
    click("保存药板")
    click("标记已服用")
    find("撤销记录")
    # Independently reopen the old app, proving the fixture was persisted.
    shell("am", "force-stop", PACKAGE)
    launch()
    find("撤销记录")
    print("Previous signed package synthetic board and medication record persisted", flush=True)
    shell("am", "force-stop", PACKAGE)
    assert "Success" in adb("install", "-r", args.candidate), "In-place candidate install failed"
    assert package_state(args.candidate_code) == first, "First install time changed"
    launch()
    find("撤销记录")
    print("In-place upgrade passed: same first install time, expected version code, persisted synthetic record", flush=True)


if __name__ == "__main__":
    main()

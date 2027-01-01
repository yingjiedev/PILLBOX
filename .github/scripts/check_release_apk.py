"""Compare the built unsigned APK's aapt metadata with the checked-in release config."""
import re
import sys
from pathlib import Path


def one(pattern: str, text: str) -> str:
    values = re.findall(pattern, text, re.MULTILINE)
    if len(values) != 1:
        raise ValueError(f"Expected exactly one match for {pattern}: {values}")
    return values[0]


def verify(config: str, badging: str) -> None:
    expected = {
        "package": one(r'^\s*applicationId\s*=\s*"([^"]+)"\s*$', config),
        "versionCode": one(r'^\s*versionCode\s*=\s*(\d+)\s*$', config),
        "versionName": one(r'^\s*versionName\s*=\s*"([^"]+)"\s*$', config),
        "minSdk": one(r'^\s*minSdk\s*=\s*(\d+)\s*$', config),
        "targetSdk": one(r'^\s*targetSdk\s*=\s*(\d+)\s*$', config),
    }
    actual = {
        "package": one(r"^package: name='([^']+)'", badging),
        "versionCode": one(r"^package: [^\n]*\bversionCode='(\d+)'", badging),
        "versionName": one(r"^package: [^\n]*\bversionName='([^']+)'", badging),
        "minSdk": one(r"^sdkVersion:'(\d+)'\s*$", badging),
        "targetSdk": one(r"^targetSdkVersion:'(\d+)'\s*$", badging),
    }
    major = re.search(r"\bversionCodeMajor='(\d+)'", badging)
    if major and major.group(1) != "0":
        raise ValueError("Nonzero versionCodeMajor is unsupported by the updater")
    if expected != actual or actual["package"] != "com.pillbox.app":
        raise ValueError(f"Unexpected release APK: expected {expected}, actual {actual}")
    if (not re.fullmatch(r"(?:0|[1-9]\d*)\.(?:0|[1-9]\d*)\.(?:0|[1-9]\d*)", actual["versionName"])
            or not 1 <= int(actual["versionCode"]) <= 2_100_000_000):
        raise ValueError("Release version is incompatible with the updater")
    if re.search(r"^application-debuggable\s*$", badging, re.MULTILINE):
        raise ValueError("Release APK must not be debuggable")
    print("Unsigned release metadata verified:", actual)


if __name__ == "__main__":
    verify(*(Path(path).read_text(encoding="utf-8") for path in sys.argv[1:]))

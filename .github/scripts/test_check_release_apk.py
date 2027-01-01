"""Fast checks of the release preflight parser; fixtures are not real APK evidence."""
import unittest
from check_release_apk import verify


class ReleaseApkTest(unittest.TestCase):
    config = '''
        applicationId = "com.pillbox.app"
        versionCode = 4
        versionName = "0.4.0"
        minSdk = 26
        targetSdk = 36
    '''
    badging = """package: name='com.pillbox.app' versionCode='4' versionName='0.4.0' platformBuildVersionName='16'
sdkVersion:'26'
targetSdkVersion:'36'
"""

    def test_exact_metadata(self):
        verify(self.config, self.badging)

    def test_metadata_mismatches(self):
        for old, new in (
            ("name='com.pillbox.app'", "name='com.pillbox.app.debug'"),
            ("versionCode='4'", "versionCode='3'"),
            ("versionName='0.4.0'", "versionName='0.4.0-debug'"),
            ("sdkVersion:'26'", "sdkVersion:'25'"),
            ("targetSdkVersion:'36'", "targetSdkVersion:'35'"),
        ):
            with self.subTest(old=old), self.assertRaises(ValueError):
                verify(self.config, self.badging.replace(old, new))

    def test_rejects_debuggable(self):
        with self.assertRaises(ValueError):
            verify(self.config, self.badging + "application-debuggable\n")

    def test_rejects_version_major(self):
        with self.assertRaises(ValueError):
            verify(self.config, self.badging.replace("versionCode='4'", "versionCode='4' versionCodeMajor='1'"))

    def test_rejects_invalid_version(self):
        with self.assertRaises(ValueError):
            verify(self.config.replace("0.4.0", "0.04.0"), self.badging.replace("0.4.0", "0.04.0"))

    def test_rejects_missing_metadata(self):
        with self.assertRaises(ValueError):
            verify(self.config, self.badging.replace("targetSdkVersion:'36'\n", ""))


if __name__ == '__main__':
    unittest.main()

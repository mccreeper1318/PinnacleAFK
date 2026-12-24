import unittest

from release_version import validate


class ReleaseVersionTest(unittest.TestCase):
    def test_supported_versions_prefixes_and_stages(self):
        for base in ("26.4-1.2.1", "26.4.1-1.2.1", "1.21.11-1.2.1"):
            for prefix in ("", "v", "v."):
                for suffix in ("", "-alpha.1", "-beta.1", "-rc.2"):
                    with self.subTest(base=base, prefix=prefix, suffix=suffix):
                        tag = prefix + base + suffix
                        self.assertEqual(
                            validate(tag, base, bool(suffix)),
                            {
                                "tag": tag,
                                "version": base + suffix,
                                "base_version": base,
                                "prerelease": str(bool(suffix)).lower(),
                            },
                        )

    def test_invalid_tags(self):
        for tag in (
            "26-1.2.1", "26.4.1.2-1.2.1", "26.4.1-1.2",
            "26.4.1-1.2.1-beta", "26.4.1-1.2.1-beta.x",
            "26.4.1-1.2.1-preview.1", "26.4.1-1.2.1-beta.1-extra",
            "26.4.1-1.2.1 ", "26.4.1-1.2.1\nversion=bad",
        ):
            with self.subTest(tag=tag), self.assertRaisesRegex(ValueError, "Invalid"):
                validate(tag, "26.4.1-1.2.1", False)

    def test_wrong_release_type(self):
        for tag, prerelease in (
            ("26.4.1-1.2.1", True),
            ("26.4.1-1.2.1-beta.1", False),
        ):
            with self.subTest(tag=tag), self.assertRaisesRegex(ValueError, "release type"):
                validate(tag, "26.4.1-1.2.1", prerelease)

    def test_wrong_project_version(self):
        with self.assertRaisesRegex(ValueError, "Gradle project version"):
            validate("26.4.1-1.2.1-beta.1", "26.4-1.2.1", True)
        with self.assertRaisesRegex(ValueError, "Gradle project version"):
            validate("26.4.1-1.2.1", "26.4.1-1.2.2", False)
        with self.assertRaisesRegex(ValueError, "Gradle project version"):
            validate("26.4.1-1.2.1", "", False)


if __name__ == "__main__":
    unittest.main()

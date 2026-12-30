import pathlib
import sys
import unittest

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parent.parent))
import sync_copy  # noqa: E402


class SyncCopy(unittest.TestCase):
    here = {"main/Engine.kt": "a", "main/Worker.kt": "b", "main/Host.kt": "c", "test/OnlyHere.kt": "d"}
    there = {"main/Engine.kt": "a", "main/Worker.kt": "x", "main/App.kt": "y", "test/OnlyThere.kt": "z"}
    noted = {"main/Worker.kt": ("b", "x", "asks the host"), "main/Host.kt": ("c", "-", "the host"), "main/App.kt": ("-", "y", "the app")}

    def problems(self, here=here, there=there, noted=noted):
        return list(sync_copy.problems(sync_copy.differences(here, there), noted))

    def test_differences_with_their_reasons_pass(self):
        self.assertEqual([], self.problems())

    def test_a_difference_without_a_line(self):
        self.assertEqual(["main/Engine.kt: differs from HealthLog Sync and no line says why"], self.problems(here=self.here | {"main/Engine.kt": "changed"}))

    def test_a_file_only_one_side_has(self):
        self.assertEqual(["main/New.kt: differs from HealthLog Sync and no line says why"], self.problems(there=self.there | {"main/New.kt": "n"}))
        self.assertEqual(["main/New.kt: differs from HealthLog Sync and no line says why"], self.problems(here=self.here | {"main/New.kt": "n"}))

    def test_a_change_on_either_side_asks_again(self):
        self.assertEqual(["main/Worker.kt: has changed since its reason was written"], self.problems(here=self.here | {"main/Worker.kt": "changed"}))
        self.assertEqual(["main/Worker.kt: has changed since its reason was written"], self.problems(there=self.there | {"main/Worker.kt": "changed"}))

    def test_a_line_for_a_file_that_is_the_same(self):
        self.assertEqual(["main/Worker.kt: is the same in both, take its line out"], self.problems(here=self.here | {"main/Worker.kt": "x"}))

    def test_an_empty_reason(self):
        self.assertEqual(["main/Worker.kt: has no reason"], self.problems(noted=self.noted | {"main/Worker.kt": ("b", "x", " ")}))

    def test_a_shared_test_counts(self):
        self.assertEqual(
            ["test/Engine.kt: differs from HealthLog Sync and no line says why"],
            self.problems(here=self.here | {"test/Engine.kt": "1"}, there=self.there | {"test/Engine.kt": "2"}),
        )


if __name__ == "__main__":
    unittest.main()

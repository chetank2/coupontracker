import unittest
from check_indus_apk import layout_errors


class NativeLayoutTest(unittest.TestCase):
    def test_flexible(self):
        self.assertEqual([], self.errors())

    def test_small_alignment(self):
        self.assertTrue(self.errors(align="1000"))

    def test_incongruent_offsets(self):
        self.assertTrue(self.errors(offset="1000"))

    def test_large_alignment_cannot_mask_relro(self):
        self.assertTrue(self.errors(align="10000", relro="1000"))

    def errors(self, align="4000", offset="0", relro="4000"):
        report = (f"LOAD {offset} 0 0 1000 6000 RW {align}\n"
                  f"GNU_RELRO 0 0 0 1000 {relro} R 1")
        return list(layout_errors(report, 16384))


if __name__ == "__main__":
    unittest.main()

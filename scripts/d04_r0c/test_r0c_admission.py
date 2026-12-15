import unittest

from r0c_admission import validate_unlocked, validate_users
from r0c_bounds import BoundaryError

PM = "Users:\n\tUserInfo{0:Owner:13} running\n\tUserInfo{10:Vault Profile:c10} running\n"
VERBOSE = (
    "2 users:\n"
    "0: id=0, name=REDACTED, type=full.SYSTEM, "
    "flags=ADMIN|FULL|INITIALIZED|PRIMARY|SYSTEM (running) (current)\n"
    "1: id=10, name=Vault Profile, type=com.motorola.usertype.profile.VAULT, "
    "flags=DISABLED|INITIALIZED|PROFILE|VAULT_PROFILE (parentId=0) (running) (profile-owner)\n"
)


class AdmissionUsersTest(unittest.TestCase):
    def test_accepted_api33_verbose_shape(self):
        validate_users(PM, VERBOSE)

    def test_rejects_enabled_extra_or_legacy_profile(self):
        cases = (
            VERBOSE.replace("DISABLED|", ""),
            VERBOSE + "2: id=11, name=Other, type=profile.MANAGED, flags=INITIALIZED\n",
            VERBOSE.replace("1: id=10, ", "UserInfo{10:"),
            VERBOSE.replace("(parentId=0)", "(parentId=11)"),
            VERBOSE.replace("(current)", ""),
        )
        for case in cases:
            with self.subTest(case=case[-100:]), self.assertRaises(BoundaryError):
                validate_users(PM, case)

    def test_unlock_known_false_forms(self):
        for line in ("mShowingLockscreen=false", "isKeyguardShowing=false", "Keyguard showing: false"):
            with self.subTest(line=line):
                validate_unlocked(line)

    def test_unlock_ambiguous_or_contradictory_fails_closed(self):
        for text in ("", "mDreamingLockscreen=false", "Keyguard showing: unknown",
                     "mShowingLockscreen=true", "isKeyguardShowing=false\nmShowingLockscreen=true"):
            with self.subTest(text=text), self.assertRaises(BoundaryError):
                validate_unlocked(text)


if __name__ == "__main__":
    unittest.main()

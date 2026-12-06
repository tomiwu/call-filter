import os
import sys
import unittest

sys.path.insert(0, os.path.dirname(__file__))
from redact_secrets import MASK, redact  # noqa: E402

# All values below are invented. None of them is a real token or a real phone number.
FAKE_PAT = "github_pat_11AAAAAAA0FakeFakeFake_FakeValueForTestOnly0123456789abcdefABCDEF"
FAKE_OAUTH = "gho_FakeTokenForTestOnly0123456789abcd"
FAKE_TELEGRAM = "123456789:AAFakeTelegramTokenForTestsOnly_0123456"
FAKE_NUMBER = "+48 500 000 000"
FAKE_NUMBER_COMPACT = "48500500500"
FAKE_NUMBER_LOCAL = "500-600-700"
SAMPLE_LOG = (
    f"git push https://x-access-token:{FAKE_PAT}@github.com/tomiwu/call-filter\n"
    f"telegram bot api getMe token={FAKE_TELEGRAM}\n"
    f"screened unknown caller {FAKE_NUMBER} compact={FAKE_NUMBER_COMPACT} local={FAKE_NUMBER_LOCAL}\n"
)


class RedactTest(unittest.TestCase):
    def test_sample_log_has_no_fake_pat_or_phone_after_redaction(self):
        out = redact(SAMPLE_LOG, {})
        for secret in (FAKE_PAT, FAKE_TELEGRAM, FAKE_NUMBER, FAKE_NUMBER_COMPACT, FAKE_NUMBER_LOCAL):
            self.assertNotIn(secret, out, msg=f"sample log still contains {secret!r}")

    def test_named_environment_value_is_removed(self):
        env = {"CLAUDE_CODE_OAUTH_TOKEN": "plain-value-without-shape-42"}
        out = redact("token=plain-value-without-shape-42", env)
        self.assertEqual(out, f"token={MASK}")

    def test_token_shapes_are_removed(self):
        log = f"a {FAKE_OAUTH} b {FAKE_TELEGRAM} c Authorization: Bearer abcdefgh12345"
        out = redact(log, {})
        for value in (FAKE_OAUTH, FAKE_TELEGRAM, "abcdefgh12345"):
            self.assertNotIn(value, out)

    def test_phone_numbers_are_removed(self):
        self.assertNotIn("500 000 000", redact(f"call from {FAKE_NUMBER} dropped", {}))
        self.assertNotIn(FAKE_NUMBER_COMPACT, redact(f"compact {FAKE_NUMBER_COMPACT}", {}))

    def test_telegram_secret_env_name_is_removed(self):
        fake_token = "plain-telegram-token-for-test-only-0123456789"
        env = {"telegramBotToken-callfilter": fake_token}
        out = redact(f"configured token={fake_token}", env)
        self.assertEqual(out, f"configured token={MASK}")

    def test_normal_text_stays(self):
        self.assertEqual(redact("issue 12 merged in 3 min", {}), "issue 12 merged in 3 min")


if __name__ == "__main__":
    unittest.main()

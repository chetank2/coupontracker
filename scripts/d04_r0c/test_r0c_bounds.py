import os
import sys
import tempfile
import unittest
from pathlib import Path

from r0c_bounds import BoundaryError, LOGCAT_CAP, run_one
import r0c_c0_step


class BoundedProcessTest(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.addCleanup(self.tmp.cleanup)
        self.output = Path(self.tmp.name) / "output"

    def command(self, source):
        return (sys.executable, "-c", source)

    def test_records_exit_and_hashes(self):
        result = run_one(self.command("print('ok')"), self.output, 90)
        self.assertEqual(result["exit"], 0)
        self.assertEqual(result["stdout_bytes"], 3)
        self.assertEqual(len(result["stdout_sha256"]), 64)

    def test_stdout_stderr_and_line_overflow(self):
        for index, (source, stdout_cap, stderr_cap) in enumerate((
            ("import sys;sys.stdout.write('a'*100)", 10, 1000),
            ("import sys;sys.stderr.write('a'*100)", 1000, 10),
            ("import sys;sys.stdout.write('a'*9000)", 10000, 1000),
            ("import sys;sys.stdout.write('a'*1100000)", LOGCAT_CAP, 1000),
            ("import sys,time;sys.stdout.write('a'*8000);sys.stdout.flush();time.sleep(.02);"
             "sys.stdout.write('b'*400)", 10000, 1000),
        )):
            with self.subTest(index=index), self.assertRaises(BoundaryError):
                run_one(self.command(source), Path(self.tmp.name) / f"out{index}", 90,
                        stdout_cap=stdout_cap, stderr_cap=stderr_cap)

    def test_live_log_overflow(self):
        original = r0c_c0_step.LOG_ARGV
        r0c_c0_step.LOG_ARGV = self.command(
            f"import sys;sys.stdout.write(('a'*8000+'\\n')*{LOGCAT_CAP // 8000 + 2})"
        )
        try:
            live = r0c_c0_step.LiveLog(Path(self.tmp.name) / "live-log")
            self.assertTrue(live.done.wait(5))
            self.assertIsInstance(live.error, BoundaryError)
        finally:
            r0c_c0_step.LOG_ARGV = original

    def test_hang_and_descendant_are_killed(self):
        child_pid_file = Path(self.tmp.name) / "child-pid"
        source = (
            "import subprocess,sys,time;"
            "p=subprocess.Popen([sys.executable,'-c','import time;time.sleep(1000)']);"
            f"open({str(child_pid_file)!r},'w').write(str(p.pid));"
            "time.sleep(1000)"
        )
        # Force a short deadline without changing production allowed timeouts.
        import r0c_bounds
        original = r0c_bounds.time.monotonic
        start = original()
        r0c_bounds.time.monotonic = lambda: start + 1000 if child_pid_file.exists() else original()
        try:
            with self.assertRaisesRegex(BoundaryError, "timeout"):
                run_one(self.command(source), self.output, 90)
        finally:
            r0c_bounds.time.monotonic = original
        if child_pid_file.exists():
            child_pid = int(child_pid_file.read_text())
            try:
                os.kill(child_pid, 0)
            except ProcessLookupError:
                pass
            else:
                # A zombie can still have a PID; ensure it is not running.
                status = Path(f"/proc/{child_pid}/stat")
                if status.exists():
                    self.assertEqual(status.read_text().split()[2], "Z")


if __name__ == "__main__":
    unittest.main()

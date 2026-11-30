"""Control-channel behavior only, with a fake child and fake process-group signals."""
import importlib.util,io,signal,subprocess,threading,unittest
from pathlib import Path
from unittest.mock import patch

spec=importlib.util.spec_from_file_location('recording_bridge',Path(__file__).with_name('recording_bridge.py'))
bridge=importlib.util.module_from_spec(spec);spec.loader.exec_module(bridge)

class RecordingBridgeTests(unittest.TestCase):
    def exercise(self,input_text,timeout=False):
        stopped=threading.Event();signals=[]
        class Child:
            pid=12345
            def poll(self):return 0 if stopped.is_set() else None
            def wait(self,timeout=None):
                if timeout is not None and timeout_mode:raise subprocess.TimeoutExpired('fixture-recorder',timeout)
                if not stopped.wait(2):raise AssertionError('stop signal not delivered')
                return 0
            def kill(self):stopped.set()
        timeout_mode=timeout
        def send(pid,sig):
            self.assertEqual(pid,12345);signals.append(sig)
            if not timeout_mode or sig==signal.SIGKILL:stopped.set()
        with patch.object(bridge.sys,'argv',['bridge','/app tools/scrcpy','--serial=device;literal']),patch.object(bridge.sys,'stdin',io.StringIO(input_text)),patch.object(bridge.subprocess,'Popen',return_value=Child()) as popen,patch.object(bridge.os,'killpg',side_effect=send,create=True):
            result=bridge.main()
        self.assertTrue(popen.call_args.kwargs['start_new_session'])
        self.assertEqual(popen.call_args.args[0],['/app tools/scrcpy','--serial=device;literal'])
        self.assertEqual(popen.call_args.kwargs['stdin'],subprocess.DEVNULL)
        return result,signals
    def test_stop_gracefully_signals_owned_group(self):
        self.assertEqual(self.exercise('STOP\n'),(0,[signal.SIGINT]))
    def test_parent_eof_stops_recorder(self):
        self.assertEqual(self.exercise(''),(0,[signal.SIGINT]))
    def test_unresponsive_child_reports_failure(self):
        # Windows does not expose SIGKILL; it is a POSIX-only protocol constant here.
        with patch.object(bridge.signal,'SIGKILL',9,create=True):
            self.assertEqual(self.exercise('STOP\n',True),(2,[signal.SIGINT,9]))

if __name__=='__main__':unittest.main()

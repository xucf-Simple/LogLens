"""Mac recorder owner. STOP or parent EOF sends SIGINT and waits for final mux."""
import os,signal,subprocess,sys,threading

def main():
    if len(sys.argv)<3:
        print("ERROR: recording arguments missing",flush=True);return 2
    child=subprocess.Popen(sys.argv[1:],stdin=subprocess.DEVNULL,stdout=sys.stdout,stderr=sys.stdout,start_new_session=True)
    failed=threading.Event()
    def stop():
        try:
            sys.stdin.readline()
            if child.poll() is None:
                os.killpg(child.pid,signal.SIGINT)
                try:child.wait(timeout=10)
                except subprocess.TimeoutExpired:
                    failed.set();os.killpg(child.pid,signal.SIGKILL)
        except ProcessLookupError:pass
        except Exception as error:
            failed.set();print("ERROR:",error,flush=True)
            if child.poll() is None:child.kill()
    threading.Thread(target=stop,daemon=True).start()
    try:
        code=child.wait();return 2 if failed.is_set() else code
    finally:
        if child.poll() is None:child.kill()
if __name__=='__main__':sys.exit(main())

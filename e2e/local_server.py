"""Runs the account's checks against Supabase itself, started on this machine for that.

    python3 e2e/local_server.py                      # the contract, then the app's scenarios
    python3 e2e/local_server.py e2e/run.py --real-server backup    # any script of e2e/ instead

The database, the functions, the mails and the limits are the ones in `supabase/`, so this
shows what a new project would get from the repository, and it needs neither the hosted
project nor a secret. It takes Docker, `npx` and about 1 GB of memory. Nothing of it is left
afterwards but the images, and it answers on this machine only.
"""

import json
import os
import re
import secrets
import shutil
import signal
import subprocess
import sys
import time

from check_config import MAILS
from device import ROOT

NAME = "weight-tracker-e2e"
HOME = ROOT / "e2e/.supabase"
CLI = ("npx", "--yes", "supabase@3.8.0")

# What the app does not use, and the mail that would really be sent.
OFF = ("realtime", "studio", "storage", "analytics", "db.seed", "auth.email.smtp")
CHECKS = (("e2e/verify_backend.py",), ("e2e/run.py", "--real-server"))


def configure(admin_secret):
    """A copy of supabase/, changed only where a machine of one's own has to differ."""
    shutil.rmtree(HOME, ignore_errors=True)
    shutil.copytree(ROOT / "supabase", HOME / "supabase")
    path = HOME / "supabase/config.toml"
    text = re.sub(r'(?m)^project_id = .*$', f'project_id = "{NAME}"', path.read_text(encoding="utf-8"))
    for section in OFF:
        text, found = re.subn(
            rf"(?m)^(\[{re.escape(section)}\]\n(?:(?!\[).*\n)*?)enabled = true", r"\1enabled = false", text)
        if found != 1:
            sys.exit(f"supabase/config.toml has no [{section}] that is switched on")
    path.write_text(text + "\n[functions.e2e-admin]\nverify_jwt = false\n", encoding="utf-8")
    (HOME / "supabase/functions/.env").write_text(f"E2E_ADMIN_SECRET={admin_secret}\n", encoding="utf-8")


def supabase(*args):
    """In a session of its own, or Ctrl-C would also reach the command that clears up. A start
    that was broken off is waited for: until it is gone it goes on making containers."""
    child = subprocess.Popen([*CLI, *args, "--network-id", NAME], cwd=HOME, text=True,
                             stdout=subprocess.PIPE, stderr=subprocess.PIPE, start_new_session=True)
    try:
        out, err = child.communicate()
    except BaseException:
        leave_alone()
        end(child)
        raise
    return subprocess.CompletedProcess(child.args, child.returncode, out, err)


def end(child):
    """All of its session: `npx` is only what started the command."""
    for told in (signal.SIGTERM, signal.SIGKILL):
        try:
            os.killpg(child.pid, told)
            for _ in range(100):
                child.poll()
                os.killpg(child.pid, 0)
                time.sleep(0.1)
        except ProcessLookupError:
            return


def start():
    """Where it answers, and the key the app would carry."""
    print("starting Supabase from supabase/ ...", flush=True)
    # Docker opens a port to the whole network unless the network says otherwise.
    subprocess.run(["docker", "network", "create", "--opt",
                    "com.docker.network.bridge.host_binding_ipv4=127.0.0.1", NAME], capture_output=True)
    started = supabase("start")
    if started.returncode:
        sys.exit(f"it did not start:\n{started.stderr[-3000:]}")
    # The database takes any password on its port, so nobody else may reach it.
    ports = subprocess.run(["docker", "ps", "--filter", f"name=_{NAME}", "--format", "{{.Ports}}"],
                           capture_output=True, text=True, check=True).stdout
    if "0.0.0.0:" in ports or "[::]:" in ports:
        sys.exit(f"it answers to the whole network, so it was stopped:\n{ports}")
    wait_for_templates()
    return json.loads(supabase("status", "--output", "json").stdout)


def wait_for_templates():
    """The first mails after a start have a link and no code: the server that sends them is up
    before the one it fetches the templates from, and asks again ten seconds later."""
    for _ in range(60):
        log = subprocess.run(["docker", "logs", f"supabase_auth_{NAME}"], capture_output=True, text=True)
        events = [json.loads(line) for line in (log.stdout + log.stderr).splitlines()
                  if '"event":"templatemailer_' in line]
        missed = max((e["time"] for e in events if e["level"] == "error"), default="")
        loaded = {e.get("mail_type") for e in events if e["level"] == "info" and e["time"] > missed}
        if loaded >= set(MAILS):
            return
        time.sleep(1)
    sys.exit("the mails still have no template a minute after the start")


def stop():
    stopped = supabase("stop", "--no-backup")
    if stopped.returncode:
        # The folder is what the containers can be stopped with by hand.
        return print(f"it did not stop, so {HOME} was kept:\n{stopped.stderr[-3000:]}", file=sys.stderr)
    subprocess.run(["docker", "network", "rm", NAME], capture_output=True)
    shutil.rmtree(HOME, ignore_errors=True)


def run(script, args, env):
    """One of our own scripts. Stopped, it is told once and waited for: `run.py` has emulators
    to give back. In a session of its own, or Ctrl-C would reach it a second time."""
    child = subprocess.Popen([sys.executable, str(ROOT / script), *args], env=env, start_new_session=True)
    try:
        return child.wait()
    except BaseException:
        leave_alone()
        child.terminate()
        child.wait()
        raise


def leave_alone():
    """From here on it is only clearing up, and another Ctrl-C would leave half of it."""
    for told in (signal.SIGINT, signal.SIGTERM):
        signal.signal(told, signal.SIG_IGN)


def main():
    if {"-h", "--help"} & set(sys.argv[1:]):
        print(__doc__.strip())
        return 0
    for tool in ("docker", "npx"):
        if not shutil.which(tool):
            sys.exit(f"this needs {tool}, and it is not on the PATH")
    # Told to stop, it still goes through the `finally` below.
    for told in (signal.SIGINT, signal.SIGTERM):
        signal.signal(told, lambda *_: sys.exit("stopped"))
    admin_secret = secrets.token_hex(16)
    configure(admin_secret)
    try:
        server = start()
        env = os.environ | {
            "SUPABASE_URL": server["API_URL"], "SUPABASE_KEY": server["PUBLISHABLE_KEY"],
            "E2E_ADMIN_SECRET": admin_secret, "MAILPIT_URL": server["MAILPIT_URL"],
        }
        failed = 0
        for script, *args in ([sys.argv[1:]] if sys.argv[1:] else CHECKS):
            failed |= run(script, args, env)
        return failed
    finally:
        leave_alone()
        stop()


if __name__ == "__main__":
    sys.exit(main())

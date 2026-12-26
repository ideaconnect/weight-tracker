"""Proves every auth and backup flow against a real Supabase.

Run before touching app code, and any time the backend is in doubt:

    python3 e2e/local_server.py e2e/verify_backend.py    # one started here from supabase/
    python3 e2e/verify_backend.py                        # the hosted project

Each step prints PASS/FAIL; a non-zero exit means the backend contract the app
relies on does not hold. The codes come out of the delivered mails where those stay on this
machine. The hosted project really sends them, so there they are asked for instead.
"""

import json
import os
import pathlib
import re
import sys
import time
import tomllib
import urllib.parse
import urllib.request

import check_config
import supa

STAMP = str(int(time.time()))
EMAIL = f"delivered+e2e.verify.{STAMP}@resend.dev"
EMAIL2 = f"delivered+e2e.verify.{STAMP}.new@resend.dev"
OTHER = f"delivered+e2e.other.{STAMP}@resend.dev"
PW1, PW2 = "first-password-1", "second-password-2"
# GoTrue sends one mail a minute to the same person (max_frequency).
BETWEEN_MAILS = 61

failures = []


def check(name, ok, detail=""):
    print(f"{'PASS' if ok else 'FAIL'}  {name}" + (f"  ({detail})" if detail and not ok else ""))
    if not ok:
        failures.append(name)


INBOX = os.environ.get("MAILPIT_URL")
SUBJECTS = {kind: mail["subject"] for kind, mail in tomllib.loads(
    (supa.ROOT / "supabase/config.toml").read_text(encoding="utf-8"))["auth"]["email"]["template"].items()}
KINDS = {"signup": "confirmation", "recovery": "recovery", "email_change_new": "email_change"}
read = set()


def inbox(path):
    with urllib.request.urlopen(f"{INBOX}/api/v1/{path}", timeout=10) as r:
        return json.load(r)


def mailed_code(kind, to):
    """What somebody reads in the mail that has just come."""
    for _ in range(20):
        found = inbox("search?" + urllib.parse.urlencode({"query": f'to:"{to}"'}))["messages"]
        new = [m["ID"] for m in found if m["ID"] not in read]
        if new:
            break
        time.sleep(0.5)
    check(f"one {kind} mail arrives", len(new) == 1, f"{len(new)} to {to}")
    if not new:
        return None
    read.update(new)
    mail = inbox(f"message/{new[0]}")
    check(f"the {kind} mail has its own subject", mail["Subject"] == SUBJECTS[kind], mail["Subject"])
    codes = set(re.findall(r"\b\d{6}\b", mail["Text"]))
    check(f"the {kind} mail holds one code and no link", len(codes) == 1 and "http" not in mail["Text"], mail["Text"])
    return codes.pop() if codes else None


def code_for(action_type, email, new_email=None):
    """The hosted project has no inbox to read, but mints the same code on request."""
    if INBOX:
        return mailed_code(KINDS[action_type], new_email or email)
    kw = {"type": action_type, "email": email}
    if new_email:
        kw["new_email"] = new_email
    return supa.admin("generate_otp", **kw).get("email_otp")


# --- signup with verification ------------------------------------------------
s, b = supa.auth("/signup", {"email": EMAIL, "password": PW1})
check("signup accepted", s == 200, f"{s} {b}")
check("signup does not hand out a session before verification", not b.get("access_token"), str(b)[:120])
first_code = code_for("signup", EMAIL)

# Signing up again before the code is entered sends a new one and keeps the first password.
# The app sets the password once more after the code because of this.
time.sleep(BETWEEN_MAILS)
s, b = supa.auth("/signup", {"email": EMAIL, "password": PW2})
check("signup accepted again before the code is entered", s == 200, f"{s} {b}")

token = code_for("signup", EMAIL) or ""
s, _ = supa.auth("/verify", {"type": "signup", "email": EMAIL, "token": first_code})
check("a newer code replaces the one before it", s == 403 or first_code == token, f"{s}")
check("a signup code can be obtained", len(token) == 6, token)
check("code is six digits", len(token) == 6 and token.isdigit(), token)

s, b = supa.auth("/verify", {"type": "signup", "email": EMAIL, "token": token})
check("verify with the emailed code signs the user in", s == 200 and b.get("access_token"), f"{s} {b}")
s, b = supa.auth("/token?grant_type=password", {"email": EMAIL, "password": PW2})
check("the password of the second signup was dropped", s == 400, f"{s}")

# Which of the two it is depends on whether the project confirms phone numbers as well.
s, b = supa.auth("/signup", {"email": EMAIL, "password": PW2})
says_so = s == 422 and b.get("error_code") == "user_already_exists"
hides_it = s == 200 and b.get("identities") == [] and not b.get("access_token")
check("a signup with a taken address says so, or has no identities", says_so or hides_it, f"{s} {str(b)[:160]}")

# --- password login and refresh ----------------------------------------------
s, b = supa.auth("/token?grant_type=password", {"email": EMAIL, "password": PW1})
check("password login", s == 200 and b.get("access_token"), f"{s} {str(b)[:120]}")
access, refresh = b.get("access_token", ""), b.get("refresh_token", "")

s, b = supa.auth("/token?grant_type=refresh_token", {"refresh_token": refresh})
check("token refresh", s == 200 and b.get("access_token"), f"{s} {str(b)[:120]}")
access = b.get("access_token", access)

# --- which sessions a sign-out ends --------------------------------------------
def signed_in():
    _, b = supa.auth("/token?grant_type=password", {"email": EMAIL, "password": PW1})
    return b.get("access_token", ""), b.get("refresh_token", "")


def alive(refresh_token):
    s, b = supa.auth("/token?grant_type=refresh_token", {"refresh_token": refresh_token})
    return s == 200, b.get("access_token", "")


(this, this_refresh), (_, other_refresh) = signed_in(), signed_in()
s, _ = supa.auth("/logout?scope=local", {}, token=this)
check("signing out here is accepted", s in (200, 204), f"{s}")
check("signing out here ends this session", not alive(this_refresh)[0])
ok, access = alive(other_refresh)
check("and leaves the other phone signed in", ok)

s, b = supa.auth("/token?grant_type=password", {"email": EMAIL, "password": "wrong"})
check("wrong password rejected", s in (400, 401), f"{s}")

# --- password reset via emailed code ------------------------------------------
s, b = supa.auth("/recover", {"email": EMAIL})
check("recover request accepted", s == 200, f"{s} {b}")
recovery_code = code_for("recovery", EMAIL) or ""
check("recovery code obtained", len(recovery_code) == 6, recovery_code)
s, b = supa.auth("/verify", {"type": "recovery", "email": EMAIL, "token": recovery_code})
check("recovery code yields a session", s == 200 and b.get("access_token"), f"{s} {str(b)[:120]}")
recovery_access = b.get("access_token", "")

s, b = supa.auth("/user", {"password": PW2}, token=recovery_access, method="PUT")
check("password updated after recovery", s == 200, f"{s} {str(b)[:120]}")
s, b = supa.auth("/token?grant_type=password", {"email": EMAIL, "password": PW2})
check("login with the new password", s == 200 and b.get("access_token"), f"{s}")
access = b.get("access_token", access)

# --- password change while signed in ------------------------------------------
s, b = supa.auth("/user", {"password": PW1}, token=access, method="PUT")
check("password change while signed in", s == 200, f"{s} {str(b)[:120]}")
s, b = supa.auth("/token?grant_type=password", {"email": EMAIL, "password": PW1})
check("login with the changed password", s == 200 and b.get("access_token"), f"{s}")
access = b.get("access_token", access)

# --- email change, confirmed at the new address only ---------------------------
s, b = supa.auth("/user", {"email": EMAIL2}, token=access, method="PUT")
check("email change request accepted", s in (200, 201), f"{s} {str(b)[:120]}")
change_code = code_for("email_change_new", EMAIL, new_email=EMAIL2) or ""
check("email-change code obtained for the new address", len(change_code) == 6, change_code)
s, b = supa.auth("/verify", {"type": "email_change", "email": EMAIL2, "token": change_code})
check("email-change code verifies", s == 200, f"{s} {str(b)[:120]}")
access = b.get("access_token", access)
s, b = supa.auth("/user", token=access, method="GET")
check("user now carries the new address", b.get("email") == EMAIL2, str(b.get("email")))

# --- backups table under row-level security -----------------------------------
uid = b.get("id", "")
payload = {"version": 1, "uploadId": "upload-1", "entries": [{"date": "2026-08-28", "kg": 82.4}], "plan": {"targetKg": 75.0}}
s, b = supa.rest(
    "/backups?on_conflict=user_id",
    [{"user_id": uid, "payload": payload}],
    token=access,
    method="POST",
    prefer="resolution=merge-duplicates,return=representation",
)
check("backup upsert", s in (200, 201), f"{s} {str(b)[:160]}")

# What the app asks before every upload, and all it wants back from one.
s, b = supa.rest("/backups?select=updated_at,payload-%3E%3EuploadId", token=access, method="GET")
check(
    "the backup can be looked at without its content",
    s == 200 and len(b) == 1 and set(b[0]) == {"updated_at", "uploadId"} and b[0]["uploadId"] == "upload-1",
    f"{s} {str(b)[:160]}",
)

s, b = supa.rest("/backups?select=payload,updated_at", token=access, method="GET")
check("backup readable by its owner", s == 200 and len(b) == 1 and b[0]["payload"]["version"] == 1, f"{s} {str(b)[:160]}")
check("updated_at is server time", bool(b[0].get("updated_at")) if s == 200 and b else False)

payload["entries"].append({"date": "2026-08-29", "kg": 82.1})
s, b = supa.rest(
    "/backups?on_conflict=user_id&select=updated_at",
    [{"user_id": uid, "payload": payload}],
    token=access,
    method="POST",
    prefer="resolution=merge-duplicates,return=representation",
)
check("an upload is answered with its time and nothing else", s in (200, 201) and b and set(b[0]) == {"updated_at"}, f"{s} {str(b)[:160]}")

s, b = supa.rest(
    "/backups?on_conflict=user_id",
    [{"user_id": uid, "payload": {"version": 1, "entries": ["x" * 2_000_000]}}],
    token=access,
    method="POST",
    prefer="resolution=merge-duplicates",
)
check("a backup that is too large is refused", s in (400, 413), f"{s} {str(b)[:160]}")
s, b = supa.rest("/backups?select=payload", token=access, method="GET")
check("backup upsert over existing row, and the refused one left it alone", s == 200 and b and len(b[0]["payload"]["entries"]) == 2, f"{s} {str(b)[:160]}")
s, b = supa.rest("/backups?select=user_id", method="GET")
check("nobody reads the table without an account", s in (401, 403), f"{s} {str(b)[:120]}")

r = supa.admin("create_user", email=OTHER, password=PW1)
check("admin create_user", "id" in r, str(r)[:120])
s, b = supa.auth("/token?grant_type=password", {"email": OTHER, "password": PW1})
other_access = b.get("access_token", "")
s, b = supa.rest("/backups?select=user_id", token=other_access, method="GET")
check("another user cannot see the backup", s == 200 and b == [], f"{s} {str(b)[:120]}")
s, b = supa.rest(f"/backups?user_id=eq.{uid}", token=other_access, method="DELETE", prefer="return=representation")
check("another user cannot delete the backup", b == [], f"{s} {str(b)[:120]}")

s, b = supa.rest(f"/backups?user_id=eq.{uid}", token=access, method="DELETE", prefer="return=representation")
check("owner clears the backup", s == 200 and len(b) == 1, f"{s} {str(b)[:120]}")
s, b = supa.rest("/backups?select=user_id", token=access, method="GET")
check("backup row gone after clear", s == 200 and b == [], f"{s} {str(b)[:120]}")

# --- account deletion ----------------------------------------------------------
s, b = supa.rest("/rpc/delete_user", {}, token=access, method="POST")
check("delete_user rpc", s in (200, 204), f"{s} {str(b)[:120]}")
s, b = supa.auth("/token?grant_type=password", {"email": EMAIL2, "password": PW1})
check("deleted account cannot sign in", s in (400, 401), f"{s} {str(b)[:120]}")

# --- the admin function is narrow ----------------------------------------------
# The suite must survive the capture hook being retired.
r = supa.admin("generate_otp", type="recovery", email=OTHER)
check("codes can be minted without an inbox", len(r.get("email_otp") or "") == 6, str(r)[:160])

r = supa.admin("sql", query="select 1")
check("the arbitrary-SQL action is gone", r.get("_status") == 400, str(r)[:120])

r = supa.admin("delete_user", email="someone.real@gmail.com")
check("non-test addresses are refused", r.get("_status") == 400, str(r)[:160])

r = supa.admin("generate_otp", type="recovery", email="someone.real@gmail.com")
check("codes for non-test addresses cannot be minted", r.get("_status") == 400, str(r)[:160])

# --- the mail the codes arrive in, and the limits ------------------------------
# Everything above proves GoTrue mints a code. None of it proves the message the user
# opens contains one: on GoTrue's stock templates it holds a link and nothing else.
# The templates are committed, `supabase config push` proves the project is holding
# these exact bytes, and this proves the bytes are right.
for name, ok, found in check_config.checks():
    check(name, ok, str(found))

sample = supa.admin("generate_otp", type="recovery", email=OTHER).get("email_otp") or ""
for kind in check_config.MAILS:
    body = pathlib.Path(supa.ROOT, "supabase/templates", f"{kind}.html").read_text(encoding="utf-8")
    # What the reader actually receives, with the placeholders filled the way GoTrue
    # fills them.
    rendered = (
        body.replace("{{ .Token }}", sample)
        .replace("{{ .Email }}", EMAIL)
        .replace("{{ .NewEmail }}", EMAIL2)
    )
    check(f"{kind} mail renders the six digits", sample in rendered and len(sample) == 6, sample)
    check(f"{kind} mail leaves no placeholder unfilled", "{{" not in rendered, rendered[:120])

# --- cleanup -------------------------------------------------------------------
supa.admin("delete_user", email=OTHER)

print()
if failures:
    print(f"{len(failures)} failure(s): {failures}")
    sys.exit(1)
print("backend contract holds")

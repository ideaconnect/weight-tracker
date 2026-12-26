"""Whether supabase/ is fit for the project that holds real users. Needs no server.

    python3 e2e/check_config.py

`supabase config push` sends config.toml as it is, so a value raised for a test is a value
raised for everybody: with 720 tries in five minutes and an hour to make them, a six-digit
code can be guessed. `verify_backend.py` runs these checks as well.
"""

import pathlib
import re
import sys
import tomllib

ROOT = pathlib.Path(__file__).resolve().parents[1]
MAILS = ("confirmation", "recovery", "email_change")

# The most each may be, and what more of it would mean.
LIMITS = {
    "token_verifications": (30, "tries at a code in 5 minutes from one address"),
    "sign_in_sign_ups": (30, "sign-ins and sign-ups in 5 minutes from one address"),
    "email_sent": (100, "mails an hour, all users together"),
}
SHORTEST_PAUSE = 60  # seconds between two mails to the same person
CODE_LIFE = (600, 900)  # seconds


def seconds(duration):
    """GoTrue's "1m30s" as a number."""
    units = {"h": 3600, "m": 60, "s": 1}
    return sum(int(n) * units[u] for n, u in re.findall(r"(\d+)([hms])", duration))


def checks():
    """(what holds, whether it does, what was found) for each."""
    auth = tomllib.loads((ROOT / "supabase/config.toml").read_text(encoding="utf-8"))["auth"]
    limits, email = auth["rate_limit"], auth["email"]

    site = auth.get("site_url", "")
    yield "site_url is not a loopback placeholder", "127.0.0.1" not in site and "localhost" not in site, site

    for key, (most, what) in LIMITS.items():
        yield f"at most {most} {what} ({key})", limits[key] <= most, limits[key]
    pause = seconds(email["max_frequency"])
    yield f"{SHORTEST_PAUSE} s between two mails (max_frequency)", pause >= SHORTEST_PAUSE, pause
    life = email["otp_expiry"]
    yield "a code lives 10 to 15 minutes (otp_expiry)", CODE_LIFE[0] <= life <= CODE_LIFE[1], life
    yield "addresses are confirmed before anybody signs in", email["enable_confirmations"], ""

    for_how_long = f"{life // 60} minutes"
    policy = (ROOT / "website/privacy/index.html").read_text(encoding="utf-8")
    yield f"the privacy policy says {for_how_long}", f"Codes expire after {for_how_long}" in policy, ""

    # GoTrue's stock templates carry a link and no code, and the app waits for a code.
    for kind in MAILS:
        template = email["template"].get(kind, {})
        path = template.get("content_path")
        yield f"{kind} mail has a template and a subject of its own", bool(path and template.get("subject")), template
        if not path:
            continue
        body = (ROOT / path).read_text(encoding="utf-8")
        yield f"{kind} mail carries the code", "{{ .Token }}" in body, path
        yield f"{kind} mail sends nobody to a link", "ConfirmationURL" not in body, path
        yield f"{kind} mail says {for_how_long}", f"good for {for_how_long}" in body, path

    sql = "\n".join(p.read_text(encoding="utf-8") for p in sorted((ROOT / "supabase/migrations").glob("*.sql")))
    grant = re.search(r"grant ([a-z, ]+) on table public\.backups to authenticated", sql)
    rights = set(grant.group(1).replace(" ", "").split(",")) if grant else set()
    yield "signed-in users may use the backups table", rights == {"select", "insert", "update", "delete"}, rights
    yield "a backup has a largest size", "backups_payload_size" in sql, ""


if __name__ == "__main__":
    failed = 0
    for name, ok, found in checks():
        failed += not ok
        print(f"{'PASS' if ok else 'FAIL'}  {name}" + ("" if ok else f"  (found {found})"))
    sys.exit(f"{failed} failure(s): not fit for production" if failed else 0)

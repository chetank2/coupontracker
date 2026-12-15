#!/usr/bin/env python3
"""Parse only the ordered C0 D01 identity snapshot from bounded live logcat."""

import hashlib
import re

TAG = "CT_C0_IDENTITY"
ROLES = ("MAIN", "ENCODER", "ADAPTER")
NAMES = ("gemma-3-vision.task", "gemma-3-vision-encoder.task",
         "gemma-3-vision-adapter.task")
ROLE = re.compile(r"^row=D01 kind=ROLE role=(MAIN|ENCODER|ADAPTER) basename=([^ ]+) bytes=([0-9]+) modified=([0-9]+) stat=([0-9a-f]{16})$")
MODEL = re.compile(r"^row=D01 kind=MODEL marker=true roles=([13]) statDigest=([0-9a-f]{16})$")
IDENTITY = re.compile(r"^row=D01 kind=IDENTITY state=READY immutable=([0-9a-f]{16}) record=([0-9a-f]{64})$")
IDENTITY_RECORD = re.compile(
    r"^row=D01 kind=IDENTITY_RECORD schema=1 "
    r"modelVersion=gemma-3n-e2b-it-int4-litert-preview "
    r"source=(?:DOWNLOAD|MANUAL_IMPORT|LEGACY_BACKFILL) "
    r"assurance=(?:OBSERVED_ONLY|PUBLISHER_VERIFIED) "
    r"generation=[0-9a-f]{16} aggregate=[0-9a-f]{16}$"
)
TABLE = re.compile(r"^row=D01 kind=TABLE table=([A-Za-z_][A-Za-z0-9_]*) rows=([0-9]+) digest=([0-9a-f]{64})$")
BUSINESS = re.compile(r"^row=D01 kind=BUSINESS tables=([0-9]+) digest=([0-9a-f]{64})$")
COMPONENT = re.compile(
    r"^row=D01 kind=IDENTITY_COMPONENT role=(MAIN|ENCODER|ADAPTER) "
    r"presence=(PRESENT|ABSENT) basename=([^ ]+) bytes=([0-9]+) "
    r"assurance=([^ ]+) digest=([^ ]+)$"
)
PREFIX = re.compile(r"^.*?\bCT_C0_IDENTITY: (row=D01 .*)$")
EPOCH_UID = re.compile(
    r"^\s*([0-9]{10}\.[0-9]{3})\s+([0-9]+|shell)\s+([0-9]+)\s+([0-9]+)\s+I\s+"
    r"(CT_R0C_ANCHOR|CT_C0_IDENTITY)\s*:\s(.*)$"
)
PACKAGE = re.compile(
    r"^row=D01 kind=PACKAGE package=com\.example\.coupontracker uid=([0-9]+) "
    r"firstInstall=([0-9]+) lastUpdate=([0-9]+) versionName=1\.1\.29 versionCode=10129$"
)


def parse(log: str) -> dict[str, object]:
    lines = []
    for raw in log.splitlines():
        match = PREFIX.fullmatch(raw)
        if match:
            lines.append(match.group(1))
        elif TAG in raw:
            raise ValueError("malformed C0 tagged line")
    return parse_lines(lines)


def parse_anchored(log: str, nonce: str, expected_uid: int) -> dict[str, object]:
    if not re.fullmatch(r"[0-9a-f]{32}", nonce) or expected_uid < 1:
        raise ValueError("invalid anchor contract")
    phase, c0_pid, lines, latest = 0, None, [], 0.0
    for raw in log.splitlines():
        if "CT_R0C_ANCHOR" not in raw and "CT_C0_IDENTITY" not in raw:
            raise ValueError("unreviewed logcat tag")
        match = EPOCH_UID.fullmatch(raw)
        if match is None:
            raise ValueError("malformed epoch/UID logcat record")
        when, uid, pid, _, tag, message = match.groups()
        if float(when) < latest:
            raise ValueError("logcat time regressed")
        latest = float(when)
        if tag == "CT_R0C_ANCHOR":
            if uid not in ("shell", "2000"):
                raise ValueError("anchor UID mismatch")
            if phase == 0 and message == f"BEGIN:{nonce}":
                phase = 1
            elif phase == 1 and message == f"END:{nonce}":
                phase = 2
            else:
                raise ValueError("wrong or duplicate anchor")
        else:
            if phase != 1 or not message.startswith("row=D01 "):
                raise ValueError("stale, late, or wrong C0 marker")
            if uid == "shell" or int(uid) != expected_uid or int(pid) < 1:
                raise ValueError("C0 UID or PID mismatch")
            if c0_pid is None:
                c0_pid = int(pid)
            elif c0_pid != int(pid):
                raise ValueError("mixed C0 PID")
            lines.append(message)
    if phase != 2 or c0_pid is None:
        raise ValueError("missing invocation anchor or C0 PID")
    result = parse_lines(lines)
    if int(result["package_uid"]) != expected_uid:
        raise ValueError("C0 package UID mismatch")
    result["c0_pid"] = c0_pid
    return result


def parse_lines(lines: list[str]) -> dict[str, object]:
    if len(lines) < 5 or any(len(line.encode()) > 8192 for line in lines):
        raise ValueError("missing or overlong C0 snapshot")
    package = PACKAGE.fullmatch(lines[0])
    if package is None or not 1_000_000_000_000 <= int(package.group(3)) < 10_000_000_000_000:
        raise ValueError("missing C0 package marker")
    model = MODEL.fullmatch(lines[1])
    if not model:
        raise ValueError("missing C0 model marker")
    role_count = int(model.group(1))
    if role_count not in (1, 3):
        raise ValueError("wrong C0 role count")
    role_lines = lines[2:2 + role_count]
    roles = [ROLE.fullmatch(line) for line in role_lines]
    if any(match is None for match in roles):
        raise ValueError("malformed C0 role")
    if [match.group(1) for match in roles] != list(ROLES[:role_count]):
        raise ValueError("wrong C0 role order")
    own_stat_material = "|".join(
        f"{match.group(1)}:{match.group(2)}:{match.group(3)}:{match.group(4)}:{match.group(5)}"
        for match in roles
    )
    if hashlib.sha256(own_stat_material.encode()).hexdigest()[:16] != model.group(2):
        raise ValueError("C0 model marker digest mismatch")
    observed = {}
    for match, name in zip(roles, NAMES):
        assert match is not None
        if match.group(2) != name:
            raise ValueError("wrong C0 role path")
        size, modified = int(match.group(3)), int(match.group(4))
        if size < 1 or not 1_000_000_000_000 <= modified < 10_000_000_000_000:
            raise ValueError("invalid C0 size or epoch milliseconds")
        observed[match.group(1)] = (name, size, modified)
    offset = 2 + role_count
    identity = IDENTITY.fullmatch(lines[offset]) if offset < len(lines) else None
    if identity is None:
        raise ValueError("missing C0 identity")
    if offset + 1 >= len(lines) or IDENTITY_RECORD.fullmatch(lines[offset + 1]) is None:
        raise ValueError("missing C0 identity record")
    components = [COMPONENT.fullmatch(line) for line in lines[offset + 2:offset + 5]]
    if any(match is None for match in components):
        raise ValueError("C0 identity component cardinality")
    if [match.group(1) for match in components] != list(ROLES):
        raise ValueError("C0 identity component order")
    material = {}
    for match, name in zip(components, NAMES):
        assert match is not None
        role, presence, basename, byte_size = match.group(1, 2, 3, 4)
        if role in observed:
            expected = observed[role]
            if presence != "PRESENT" or basename != name or int(byte_size) != expected[1]:
                raise ValueError("C0 role and identity disagreement")
            material[role] = f"{role}|PRESENT|{name}|{expected[1]}|{expected[2]}\n"
        else:
            if presence != "ABSENT" or basename != "ABSENT" or byte_size != "0":
                raise ValueError("C0 absent role disagreement")
            material[role] = f"{role}|ABSENT||-1|-1\n"
    digest = hashlib.sha256("".join(material[role] for role in sorted(material)).encode()).hexdigest()
    rest = lines[offset + 5:]
    if not rest or not BUSINESS.fullmatch(rest[-1]):
        raise ValueError("C0 business marker order")
    tables = [TABLE.fullmatch(line) for line in rest[:-1]]
    if not tables or any(match is None for match in tables):
        raise ValueError("missing C0 table evidence")
    if len({match.group(1) for match in tables}) != len(tables):
        raise ValueError("duplicate C0 table")
    coupons = [match for match in tables if match.group(1) == "coupons"]
    if len(coupons) != 1 or coupons[0].group(2) != "7":
        raise ValueError("retained Coupon baseline mismatch")
    business = BUSINESS.fullmatch(rest[-1])
    if business is None or int(business.group(1)) != len(tables):
        raise ValueError("C0 business aggregate mismatch")
    return {"identity_record_sha256": identity.group(2),
            "immutable_prefix": identity.group(1), "model_stat_sha256": digest,
            "last_update_millis": package.group(3),
            "package_uid": package.group(1),
            "coupon_rows": 7, "c0_coupon_sha256": coupons[0].group(3),
            "business_digest": business.group(2)}

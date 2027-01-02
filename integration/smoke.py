"""Exercise real local services and fresh, synthetic accounts. Never target a shared database."""

import os, urllib.request as r, urllib.error, json, uuid, sys

if os.environ.get("CAMPUS_TEST_DATA") != "1":
    sys.exit("仅用于测试库。确认后设置 CAMPUS_TEST_DATA=1")
admin_contact = os.environ["UM_ADMIN"]
pw = os.environ["UM_ADMIN_PASSWORD"]


def call(
    port,
    path,
    token="",
    data=None,
    status=200,
    method=None,
    extra={},
    content="application/json",
):
    h = {"Idempotency-Key": uuid.uuid4().hex, "Content-Type": content, **extra}
    if token:
        h["Authorization"] = "Bearer " + token
    req = r.Request(
        "http://127.0.0.1:" + str(port) + path,
        data=(
            data
            if isinstance(data, bytes) or data is None
            else json.dumps(data).encode()
        ),
        headers=h,
        method=method,
    )
    try:
        res = r.urlopen(req, timeout=10)
    except urllib.error.HTTPError as e:
        res = e
    raw = res.read()
    try:
        val = json.loads(raw) if raw else {}
    except Exception:
        val = {}
    if res.status != status:
        raise AssertionError(
            f'{port} {path} 应返回 {status}，实际 {res.status} {val.get("msg","") if isinstance(val,dict) else ""}'
        )
    print(port, path.split("?")[0], res.status)
    return val.get("data", val) if isinstance(val, dict) else val


def a(path, *args, **kw):
    return call(8081, "/api/v1" + path, *args, **kw)


def gift(path, *args, **kw):
    return call(8082, "/api/v1" + path, *args, **kw)


def trade(path, *args, **kw):
    return call(8080, "/api/v1" + path, *args, **kw)


student_password = uuid.uuid4().hex


def login(contact):
    return a(
        "/auth/login",
        "",
        dict(
            account=contact,
            password=pw if contact == admin_contact else student_password,
        ),
    )["accessToken"]


def register(n):
    contact = "test" + n + "@test.edu"
    reply = a("/auth/codes", "", dict(account=contact, purpose="REGISTER"))
    uid = a(
        "/auth/register",
        "",
        dict(
            account=contact,
            challengeId=reply["challengeId"],
            code=reply["localCode"],
            nickname="同学" + n,
            password=student_password,
            acceptedTerms=True,
        ),
    )["userId"]
    return uid, login(contact)


def upload(fn, path, tok, field="material"):
    import struct, zlib

    def chunk(k, b):
        return struct.pack(">I", len(b)) + k + b + struct.pack(">I", zlib.crc32(k + b))

    img = (
        b"\x89PNG\r\n\x1a\n"
        + chunk(b"IHDR", struct.pack(">IIBBBBB", 32, 32, 8, 2, 0, 0, 0))
        + chunk(b"IDAT", zlib.compress((b"\0" + b"\x22\x88\x99" * 32) * 32))
        + chunk(b"IEND", b"")
    )
    payload = (
        b'--x123\r\nContent-Disposition: form-data; name="'
        + field.encode()
        + b'"; filename="a.png"\r\nContent-Type: image/png\r\n\r\n'
        + img
        + b"\r\n--x123--\r\n"
    )
    return fn(path, tok, payload, content="multipart/form-data; boundary=x123")


def approve(uid, tok, admin):
    ref = upload(a, "/me/verification-materials", tok)["materialId"]
    app = a(
        "/me/campus-verifications",
        tok,
        dict(realName="同学", studentId=uuid.uuid4().hex[:12], materialIds=[ref]),
    )["applicationId"]
    a(
        "/admin/campus-verifications/" + str(app) + "/decision",
        admin,
        {"decision": "APPROVED"},
    )


call(8080, "/internal/closure/1", status=403, extra={"X-Campus-Key": "bad"})
call(8082, "/internal/closure/1", status=403, extra={"X-Campus-Key": "bad"})
a("/internal/identity", extra={"X-Campus-Key": "bad"}, status=403)
gift("/gift-profile", "local-1", status=401)
# One seller publishes both items. A second account must pass review before applying.
admin = login(admin_contact)
uid, t = register(uuid.uuid4().hex[:7])
assert gift("/gift-profile", t)["id"] == uid
approve(uid, t, admin)
assert gift("/gift-profile", t)["eligible"]
a("/me/profile", t, dict(nickname="跨模块学生" + str(uid)), method="PUT")
assert gift("/gift-profile", t)["nickname"] == "跨模块学生" + str(uid)
trade("/items/mine", t)
assert a("/me/closure-eligibility", t)["eligible"]
ref = upload(gift, "/files", t, "file")["ref"]
item = gift(
    "/gifts",
    t,
    dict(
        name="闲置教材",
        category="学习资料",
        conditionLevel="九成新",
        description="联调",
        images=[ref],
    ),
)
lid = str(item["listingId"])
gift("/gift-reviews/" + lid, admin, dict(decision="通过", contentVersion=1))
assert not a("/me/closure-eligibility", t)["eligible"]
ref = upload(trade, "/demo/files", t, "file")["ref"]
item = trade(
    "/items",
    t,
    dict(
        name="专业课书籍",
        category="学习资料",
        conditionLevel="九成新",
        description="联调",
        images=[ref],
        originalPrice="10.00",
        orderAcceptanceMode="自主选择",
    ),
)
tid = str(item["itemId"])
trade("/items/" + tid + "/review", t, dict(approve=True, contentVersion=1), 403)
trade("/items/" + tid + "/review", admin, dict(approve=True, contentVersion=1))
uid2, t2 = register(uuid.uuid4().hex[:7])
gift("/gifts/" + lid, t2)
trade("/intents", t2, dict(itemId=int(tid)), 403)
approve(uid2, t2, admin)
reply = gift("/claims", t2, dict(listingId=int(lid), reason="学习需要"))
intent = trade("/intents", t2, dict(itemId=int(tid), intendedPrice="10.00"))
assert not a("/me/closure-eligibility", t2)["eligible"]
assert len(a("/me/closure-eligibility", t2)["blockers"]) >= 2
seller = trade("/items/" + tid + "/seller", t2)
assert seller["id"] == uid and seller["nickname"] == "跨模块学生" + str(uid)


# The applicant has two separate outstanding obligations. Release them one at a time.
def restrict(kind, scope):
    return str(
        a(
            "/admin/users/" + str(uid2) + "/restrictions",
            admin,
            dict(kind=kind, scope=scope, reason="联调测试"),
        )["restrictionId"]
    )


def release(rid):
    a("/admin/restrictions/" + rid + "/release", admin, dict(reason="联调结束"))


gift("/claims/" + str(reply["applicationId"]) + "/withdraw", t2, {})
assert not a("/me/closure-eligibility", t2)["eligible"]
trade("/intents/" + str(intent["intentId"]) + "/withdraw", t2, {})
assert a("/me/closure-eligibility", t2)["eligible"]
rid = restrict("LIMIT", "GIFT")
assert not gift("/gift-profile", t2)["eligible"]
gift("/claims", t2, dict(listingId=int(lid), reason="已限制"), 403)
release(rid)
assert gift("/gift-profile", t2)["eligible"]
rid = restrict("LIMIT", "BUY")
trade("/intents", t2, dict(itemId=int(tid)), 403)
release(rid)
rid = restrict("FREEZE", "ALL")
gift("/gift-profile", t2, status=401)
trade("/items/mine", t2, status=401)
release(rid)
gift("/gift-profile", t2, status=401)
trade("/items/mine", t2, status=401)
a("/auth/sessions/current", t, method="DELETE")
gift("/gift-profile", t, status=401)
trade("/items/mine", t, status=401)
trade("/demo/login/101", "", {}, 404)
print("统一登录、双业务审核、权限生效、结清检查与会话撤销通过")

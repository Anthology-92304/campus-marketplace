"""Run only the user and recycle jars on loopback with fresh in-memory H2 databases."""
import concurrent.futures
import datetime as dt
import json
import os
from pathlib import Path
import socket
import struct
import subprocess
import tempfile
import time
import urllib.error
import urllib.request
import uuid
import zlib

ROOT = Path(__file__).resolve().parents[1]
PASSWORD = uuid.uuid4().hex
ADMIN = "manager@test.edu"
http = urllib.request.build_opener(urllib.request.ProxyHandler({}))


def port():
    with socket.socket() as s:
        s.bind(("127.0.0.1", 0))
        return s.getsockname()[1]


def request(base, path, token=None, body=None, status=200, method=None, key=None, expected_error=None):
    headers = {"Idempotency-Key": key or uuid.uuid4().hex, "Content-Type": "application/json"}
    if token:
        headers["Authorization"] = "Bearer " + token
    if isinstance(body, bytes):
        headers["Content-Type"] = "multipart/form-data; boundary=testform"
    elif body is not None:
        body = json.dumps(body).encode()
    req = urllib.request.Request(base + path, body, headers, method=method)
    try:
        response = http.open(req, timeout=10)
    except urllib.error.HTTPError as e:
        response = e
    result = json.loads(response.read())
    assert response.status == status, (path, response.status, result.get("msg"))
    if expected_error:
        assert expected_error in result.get("msg", ""), (path, result.get("msg"))
    return result.get("data")


def start(module, address, folder, processes, **env):
    jar, = (ROOT / module / "target").glob("*.jar")
    log = folder / (module + ".log")
    with log.open("wb") as stream:
        proc = subprocess.Popen([
            "java", "-Dfile.encoding=UTF-8", "-jar", str(jar), "--spring.profiles.active=local",
            "--server.port=" + address.split(":")[2], "--server.address=127.0.0.1",
            "--spring.datasource.url=jdbc:h2:mem:pilot;MODE=MySQL;DATABASE_TO_LOWER=TRUE",
        ], cwd=folder, env={k: v for k, v in {**os.environ, **env}.items() if k != "CAMPUS_KEY"},
            stdout=stream, stderr=subprocess.STDOUT)
    processes.append(proc)
    for _ in range(160):
        if proc.poll() is not None:
            break
        if "Started " in log.read_text(encoding="utf8", errors="replace"):
            time.sleep(.5)
            return
        time.sleep(.25)
    raise RuntimeError(log.read_text(encoding="utf8", errors="replace")[-2200:])


def material():
    def chunk(k, value):
        return struct.pack(">I", len(value)) + k + value + struct.pack(">I", zlib.crc32(k + value))
    png = (b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">IIBBBBB", 32, 32, 8, 2, 0, 0, 0))
           + chunk(b"IDAT", zlib.compress((b"\0" + b"\x22\x88\x99" * 32) * 32)) + chunk(b"IEND", b""))
    return (b'--testform\r\nContent-Disposition: form-data; name="material"; filename="sample.png"\r\n'
            b'Content-Type: image/png\r\n\r\n' + png + b'\r\n--testform--\r\n')


def test(user, recycle):
    assert "回收工作台" in http.open(recycle + "/", timeout=5).read().decode()
    assert b"/workbench/login" in http.open(recycle + "/office.js", timeout=5).read()
    def a(path, *args, **kwargs):
        return request(user + "/api/v1", path, *args, **kwargs)

    def d(path, *args, **kwargs):
        return request(recycle + "/api/v1/recycle", path, *args, **kwargs)

    def register(name):
        contact = name + "@test.edu"
        challenge = a("/auth/codes", body=dict(account=contact, purpose="REGISTER"))
        return a("/auth/register", body=dict(account=contact, password=PASSWORD, nickname=name, acceptedTerms=True,
                 challengeId=challenge["challengeId"], code=challenge["localCode"]))["userId"]

    def login(account):
        return a("/auth/login", body=dict(account=account, password=PASSWORD))["accessToken"]

    admin = login(ADMIN)
    try:
        http.open(urllib.request.Request(recycle+"/internal/closure/1", headers={"X-Campus-Key": "invalid"}), timeout=5)
        raise AssertionError("invalid service credential accepted")
    except urllib.error.HTTPError as error:
        assert error.code == 403
    register("student")
    student = login("student@test.edu")
    staff_id = register("staff")
    a(f"/admin/users/{staff_id}/roles", admin, dict(role="RECYCLE_STAFF"), method="PUT")
    path = "/admin/recycle-service-points/42/staff-grants"
    grant = a(path, admin, dict(staffUserId=str(staff_id)))["grantId"]
    worker = request(recycle, "/api/v1/workbench/login",
                     body=dict(account="staff@test.edu", password=PASSWORD))["accessToken"]
    assert request(recycle, "/api/v1/workbench/me", worker)["points"] == [42]
    assert d("/categories")[0]["categoryId"] == 3
    assert d("/points")[0]["servicePointId"] == 42
    point = d("/points?categoryId=3")[0]
    day = (dt.datetime.now(dt.timezone(dt.timedelta(hours=8))).date() + dt.timedelta(days=1)).isoformat()
    form = dict(categoryId=3, servicePointId=42, itemName="大学物理", quantity=2, unit="本", serviceMode=1,
                preferredTime=dict(start=day+"T09:00:00+08:00", end=day+"T10:00:00+08:00"))
    d("/applications", student, form, 403)
    ref = a("/me/verification-materials", student, material())["materialId"]
    app = a("/me/campus-verifications", student,
            dict(realName="同学", studentId=uuid.uuid4().hex[:12], materialIds=[ref]))["applicationId"]
    a(f"/admin/campus-verifications/{app}/decision", admin, {"decision": "APPROVED"})
    tasks = "/tasks?servicePointId=42"
    d(tasks, student, status=403)
    d(tasks, admin, status=403)
    d("/tasks?servicePointId=43", worker, status=403)
    print("PASS login, verification, staff and point boundaries")

    d("/applications", student, dict(form, quantity=1.5), 400)
    withdrawn = d("/applications", student, form)
    def eligibility():
        return a("/me/closure-eligibility", student)

    assert not eligibility()["eligible"] and "回收" in eligibility()["reasons"][0]
    # Users.close checks outstanding obligations before consuming the SMS code.
    a("/me/closure", student, dict(confirmed="true", password=PASSWORD), 400, expected_error="回收")
    path_to_job = "/applications/" + str(withdrawn["applicationId"])
    d(path_to_job+"/withdraw", worker, {}, 403)
    assert d(path_to_job+"/withdraw", student, {})["status"] == "已取消"
    d(path_to_job+"/decision", worker, dict(decision="拒绝", note="已撤回"), 409)
    assert d("/applications/mine", student)[0]["status"] == "已取消"
    assert eligibility()["eligible"]
    print("PASS web resources, validation and withdrawal")

    job = d("/applications", student, form, key="retry-001")
    assert job["submitTime"] and job["status"] == "待受理"
    assert d("/applications", student, form, key="retry-001") == job
    d("/applications", student, dict(form, quantity=1), 409, key="retry-001")
    url = "/applications/" + str(job["applicationId"])
    assert d(tasks, worker)[0]["applicationId"] == job["applicationId"]
    d(url+"/decision", worker, dict(decision="拒绝", note=" "), 400)
    rejected = d(url+"/decision", worker, dict(decision="拒绝", note="暂不接收"))
    assert rejected["appointmentId"] is None and d(url, student)["rejectionReason"] == "暂不接收"
    assert eligibility()["eligible"]
    print("PASS retry, conflict and rejection without appointment")

    def remaining():
        return d("/points/42/slots?categoryId=3&date="+day)["slots"][0]["remaining"]
    assert remaining() == 3
    urls = ["/applications/" + str(d("/applications", student, form)["applicationId"]) for _ in range(4)]
    assert remaining() == 3
    decision = dict(decision="受理", date=day, slotId=1, location=point["location"])

    def accept(url):
        try:
            return d(url+"/decision", worker, decision)
        except AssertionError as e:
            if e.args[0][1] != 409:
                raise
            return None

    with concurrent.futures.ThreadPoolExecutor(4) as pool:
        jobs = list(pool.map(accept, urls))
    assert jobs.count(None) == 1 and remaining() == 0
    assert not eligibility()["eligible"]
    booked = next(j for j in jobs if j)
    assert booked["scheduledTime"]["slotId"] == 1 and booked["scheduledTime"]["start"].startswith(day+"T09:00")
    url = "/applications/" + str(booked["applicationId"])
    d(url+"/decision", worker, decision, 409)
    aid = booked["appointmentId"]
    d(url+"/records", worker, dict(appointmentId=aid, recordType="进度", note="开始交接"))
    receipt = dict(appointmentId=aid, recordType="实际交接", actualCategoryId=3, actualQuantity=1,
                   actualUnit="本", actualHandoverTime=dt.datetime.now(dt.timezone.utc).isoformat())
    d(url+"/records", worker, dict(receipt, actualHandoverTime="2000-01-01T03:00:00+08:00"), 400)
    d(url+"/records", worker, dict(receipt, actualHandoverTime=day+"T23:00:00+08:00"), 400)
    assert d(url, student)["status"] == "回收中"
    result = d(url+"/records", worker, receipt, key="receipt-001")
    assert result["recordTime"] and result["status"] == "待用户确认"
    assert d(url+"/records", worker, receipt, key="receipt-001") == result
    d(url+"/records", worker, receipt, 409)
    confirm = dict(recordId=result["recordId"])
    d(url+"/confirm", worker, confirm, 403)
    d(url+"/confirm", student, dict(recordId=0), 409)
    done = d(url+"/confirm", student, confirm)
    assert done["status"] == "已完成" and d(url+"/confirm", student, confirm)["confirmTime"] == done["confirmTime"]
    print("PASS capacity race, handover and applicant-only confirmation")
    a(path+f"/{grant}/revoke", admin, dict(reason="结束值班"))
    assert not a("/me/closure-eligibility", worker)["eligible"]
    d(tasks, worker, status=403)
    d(url+"/records", worker, receipt, 403, key="receipt-001")
    request(recycle, "/api/v1/workbench/session", worker, method="DELETE")
    d(tasks, worker, status=401)
    print("PASS revocation before replay and logout")
    return student


if __name__ == "__main__":
    processes = []
    with tempfile.TemporaryDirectory() as tmp:
        try:
            users = f"http://127.0.0.1:{port()}"
            recycling = f"http://127.0.0.1:{port()}"
            while users == recycling:
                recycling = f"http://127.0.0.1:{port()}"
            key = uuid.uuid4().hex
            start("user-management", users, Path(tmp), processes, UM_ADMIN=ADMIN, UM_ADMIN_PASSWORD=PASSWORD,
                  CAMPUS_RECYCLE_KEY=key, CAMPUS_RECYCLE_URL=recycling)
            start("recycle-backend", recycling, Path(tmp), processes, CAMPUS_USER_URL=users, CAMPUS_RECYCLE_KEY=key)
            student = test(users, recycling)
            processes[-1].terminate()
            processes[-1].wait(timeout=10)
            processes.pop()
            unavailable = request(users, "/api/v1/me/closure-eligibility", student)
            assert not unavailable["eligible"] and "无法核实回收" in unavailable["reasons"][0]
            print("PASS closure checks, offline safeguard and handover timestamps")
        except Exception:
            for file in Path(tmp).glob("*.log"):
                print(file.read_text(encoding="utf8", errors="replace")[-1800:])
            raise
        finally:
            for process in reversed(processes):
                process.terminate()
                process.wait(timeout=10)

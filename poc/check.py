"""Offline transport test. Requires websockets 16 and Codex CLI."""
import hashlib, json, os, secrets, subprocess, tempfile, time
from websockets.sync.client import connect
from websockets.exceptions import InvalidStatus

url = "ws://127.0.0.1:47891"
token = secrets.token_hex(16)
with tempfile.TemporaryDirectory() as home:
    proc = subprocess.Popen(["codex","app-server","--listen",url,"--ws-auth","capability-token",
        "--ws-token-sha256",hashlib.sha256(token.encode()).hexdigest()],
        cwd=home, env={"PATH":os.environ["PATH"],"HOME":home,"CODEX_HOME":home})
    try:
        for i in range(50):
            if proc.poll() is not None: raise RuntimeError("Server stopped")
            try:
                with connect(url,proxy=None): raise AssertionError("Missing auth accepted")
            except InvalidStatus as err:
                assert err.response.status_code in (401,403)
                break
            except OSError: time.sleep(.1)
        else: raise TimeoutError()
        print("Unauthorized rejected")
        with connect(url,additional_headers={"Authorization":"Bearer "+token},proxy=None) as ws:
            def call(n, method, params):
                ws.send(json.dumps(dict(id=n,method=method,params=params)))
                while True:
                    msg=json.loads(ws.recv(timeout=8))
                    if msg.get("id")==n:
                        assert "result" in msg, msg.get("error")
                        print(method,"OK")
                        return msg["result"]
            call(1,"initialize",{"clientInfo":{"name":"md3_poc","version":"0.1"}})
            ws.send('{"method":"initialized"}')
            assert call(2,"account/read",{"refreshToken":False})["account"] is None
    finally:
        proc.terminate()
        proc.wait(timeout=5)

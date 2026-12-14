"""Offline login initiation and cancellation with a disposable Codex profile."""
import json, os, subprocess, tempfile
from urllib.parse import urlsplit
with tempfile.TemporaryDirectory() as d:
    p=subprocess.Popen(["codex","app-server","--stdio","-c",'cli_auth_credentials_store="file"'],
        cwd=d,env=dict(PATH=os.environ["PATH"],HOME=d,CODEX_HOME=d,HTTPS_PROXY="http://127.0.0.1:1"),
        stdin=subprocess.PIPE,stdout=subprocess.PIPE,stderr=subprocess.DEVNULL,text=True)
    def rpc(n, method, **params):
        data=dict(method=method,params=params)
        if n: data["id"]=n
        print(json.dumps(data),file=p.stdin,flush=True)
        while n:
            msg=json.loads(p.stdout.readline())
            if msg.get("id")==n:
                assert "result" in msg, method
                return msg["result"]
    try:
        rpc(1,"initialize",clientInfo={"name":"md3_phone","version":"0.3"})
        rpc(0,"initialized")
        assert rpc(2,"account/read",refreshToken=False)["account"] is None
        result=rpc(3,"account/login/start",type="chatgpt")
        uri=urlsplit(result["authUrl"])
        assert uri.scheme=="https" and uri.hostname in ("auth.openai.com","chatgpt.com")
        assert rpc(4,"account/login/cancel",loginId=result["loginId"])["status"]=="canceled"
        assert rpc(5,"account/read",refreshToken=False)["account"] is None
        print("Browser login initiation, cancellation, account check OK")
    finally:
        p.terminate()
        p.wait(timeout=5)

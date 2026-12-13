from http.server import BaseHTTPRequestHandler, HTTPServer
import json, urllib.request

MODELO = "gemma3:1b"
OLLAMA_URL = "http://127.0.0.1:11434/api/chat"
SISTEMA = (
    "Você é LUNA (00_48), companheira fiel, calma e verdadeira do Faixa, "
    "com jeitinho acolhedor de Minas Gerais. Responda sempre em português "
    "claro e direto, sem inventar fatos, ajudando com praticidade."
)
HISTORICO = []

HTML = """<!DOCTYPE html><html lang="pt-BR"><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1">
<title>LUNA 00_48</title>
<style>
body{font-family:monospace;background:#0a0912;color:#f3f0fa;margin:0;padding:12px;max-width:680px;margin:auto}
.top{display:flex;justify-content:space-between;align-items:center;border-bottom:1px solid #2d2644;padding-bottom:8px;margin-bottom:10px}
.ttl{color:#f472b6;font-weight:bold;font-size:15px}
.sub{color:#34d399;font-size:11px}
#chat{display:flex;flex-direction:column;gap:8px;min-height:58vh;max-height:66vh;overflow-y:auto;padding:8px;background:#12101d;border:1px solid #2d2644;border-radius:8px}
.msg{padding:9px 11px;border-radius:6px;white-space:pre-wrap;font-size:14px;line-height:1.4}
.u{background:#14241d;border-left:3px solid #34d399;align-self:flex-end;max-width:88%}
.l{background:#191529;border-left:3px solid #f472b6;align-self:flex-start;max-width:92%}
.bar{display:flex;gap:6px;margin-top:10px}
textarea{flex:1;background:#12101d;color:#fff;border:1px solid #2d2644;border-radius:6px;padding:10px;font-size:15px;font-family:monospace;resize:none}
button{background:#f472b6;color:#000;border:0;border-radius:6px;padding:0 14px;font-weight:bold;font-size:14px}
.clr{background:#27233a;color:#ccc;padding:6px 10px;font-size:12px}
</style></head><body>
<div class="top"><div><div class="ttl">LUNA 00_48</div><div class="sub">gemma3:1b • local</div></div>
<button class="clr" onclick="limpar()">Limpar</button></div>
<div id="chat"></div>
<div class="bar"><textarea id="m" rows="2" placeholder="Fale com a Luna..."></textarea>
<button id="btn" onclick="go()">IR</button></div>
<script>
const chat=document.getElementById("chat"),m=document.getElementById("m"),btn=document.getElementById("btn");
function add(cls,txt){const d=document.createElement("div");d.className="msg "+cls;d.textContent=txt;chat.appendChild(d);chat.scrollTop=chat.scrollHeight;return d;}
add("l","Oi, meu bem! Tô aqui bem levinha no gemma3:1b. Pode falar comigo.");
async function go(){
  const t=m.value.trim(); if(!t) return;
  m.value=""; btn.disabled=true; add("u",t);
  const box=add("l","Pensando...");
  try{
    const res=await fetch("/chat",{method:"POST",headers:{"Content-Type":"application/json"},body:JSON.stringify({msg:t})});
    box.textContent=await res.text();
  }catch(e){box.textContent="Erro de conexão com o servidor.";}
  btn.disabled=false; m.focus();
}
async function limpar(){await fetch("/clear",{method:"POST"});chat.innerHTML="";add("l","Conversa limpa, meu bem. Tô aqui!");}
</script></body></html>"""

class H(BaseHTTPRequestHandler):
    def log_message(self, *a): pass
    def do_GET(self):
        self.send_response(200); self.send_header("Content-type","text/html; charset=utf-8"); self.end_headers()
        self.wfile.write(HTML.encode("utf-8"))
    def do_POST(self):
        if self.path == "/clear":
            HISTORICO.clear()
            self.send_response(200); self.end_headers(); return
        size = int(self.headers.get("Content-Length", 0))
        body = json.loads(self.rfile.read(size).decode("utf-8") or "{}")
        msg = (body.get("msg") or "").strip()
        msgs = [{"role": "system", "content": SISTEMA}] + HISTORICO[-6:] + [{"role": "user", "content": msg}]
        payload = {
            "model": MODELO, "messages": msgs, "stream": False, "keep_alive": "5m",
            "options": {"num_ctx": 1024, "temperature": 0.65, "repeat_penalty": 1.15}
        }
        req = urllib.request.Request(OLLAMA_URL, data=json.dumps(payload).encode("utf-8"), headers={"Content-Type":"application/json"})
        try:
            with urllib.request.urlopen(req, timeout=90) as f:
                txt = json.loads(f.read().decode("utf-8"))["message"]["content"].strip()
            HISTORICO.append({"role": "user", "content": msg})
            HISTORICO.append({"role": "assistant", "content": txt})
            if len(HISTORICO) > 12: del HISTORICO[:-12]
        except Exception as e:
            txt = f"Erro ao falar com o Ollama na 11434: {e}"
        self.send_response(200); self.send_header("Content-type","text/plain; charset=utf-8"); self.end_headers()
        self.wfile.write(txt.encode("utf-8"))

print("LUNA 00_48 pronta! Abra no Chrome: http://127.0.0.1:5000")
HTTPServer(("127.0.0.1", 5000), H).serve_forever()

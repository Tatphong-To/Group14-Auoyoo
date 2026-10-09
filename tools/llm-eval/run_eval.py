"""รันเทียบโมเดลใน recommend feature — ใช้ RecommendationService ตัวจริง (ดู src/llmeval/LlmEvalRunner.java)

ตัวอย่าง:
  python run_eval.py --list-brands
  python run_eval.py --only Q01,Q20,M01 --rounds 1 --run-id pilot
  python run_eval.py --rounds 3

ขั้นตอน: build classpath ของ backend (mvnw -o, ไม่ดาวน์โหลด) -> compile runner -> รันทีละโมเดลตาม models.json
ก่อนเริ่มแต่ละโมเดลจะ `ollama stop` โมเดลอื่นที่ค้างอยู่ใน GPU และหยุดโมเดลนั้นเมื่อจบ (ไม่ให้ 2 โมเดลแย่ง GPU/RAM)
ใช้ Python standard library อย่างเดียว
"""
import argparse
import datetime as dt
import hashlib
import json
import os
import re
import subprocess
import sys
from pathlib import Path

HERE = Path(__file__).resolve().parent
REPO = HERE.parent.parent
BACKEND = REPO / "backend"
BUILD = HERE / "build"
M2 = Path.home() / ".m2" / "repository"
SEP = ";" if os.name == "nt" else ":"

# "[DEBUG]    group:artifact:jar[:classifier]:version:scope (version managed ...)"
DEP_LINE = re.compile(r"^\[DEBUG\]\s+([\w.\-]+):([\w.\-]+):jar(?::([\w.\-]+))?:([\w.\-]+):(compile|runtime)\b")


def mvnw():
    return str(BACKEND / ("mvnw.cmd" if os.name == "nt" else "mvnw"))


def build_classpath():
    """classpath จริงของ backend จาก dependency tree ใน debug log ของ Maven (offline) + target/classes"""
    BUILD.mkdir(exist_ok=True)
    log = subprocess.run([mvnw(), "-o", "-X", "compile"], cwd=BACKEND, capture_output=True, text=True,
                         encoding="utf-8", errors="replace")
    if log.returncode != 0:
        sys.exit("mvnw compile failed:\n" + log.stdout[-3000:])
    jars, seen = [], set()
    for line in log.stdout.splitlines():
        m = DEP_LINE.match(line)
        if not m:
            continue
        group, artifact, classifier, version, _ = m.groups()
        key = (group, artifact, classifier)
        if key in seen:
            continue
        seen.add(key)
        name = f"{artifact}-{version}" + (f"-{classifier}" if classifier else "") + ".jar"
        jar = M2.joinpath(*group.split("."), artifact, version, name)
        if not jar.exists():
            sys.exit(f"missing jar in local Maven repo: {jar}")
        jars.append(str(jar))
    if not jars:
        sys.exit("could not read dependency tree from Maven debug output")
    cp = [str(BACKEND / "target" / "classes")] + jars
    (BUILD / "classpath.txt").write_text(SEP.join(cp), encoding="utf-8")
    return SEP.join(cp)


def compile_runner(cp):
    classes = BUILD / "classes"
    classes.mkdir(parents=True, exist_ok=True)
    sources = [str(p) for p in (HERE / "src").rglob("*.java")]
    subprocess.run(["javac", "-encoding", "UTF-8", "-proc:none", "-nowarn", "-cp", cp, "-d", str(classes), *sources],
                   check=True)
    return str(classes) + SEP + cp


def loaded_models():
    out = subprocess.run(["ollama", "ps"], capture_output=True, text=True, encoding="utf-8").stdout
    return [line.split()[0] for line in out.splitlines()[1:] if line.strip()]


def stop_model(name):
    subprocess.run(["ollama", "stop", name], capture_output=True, text=True)


def available_models():
    out = subprocess.run(["ollama", "list"], capture_output=True, text=True, encoding="utf-8").stdout
    return {line.split()[0] for line in out.splitlines()[1:] if line.strip()}


def _cmd(args):
    try:
        p = subprocess.run(args, capture_output=True, text=True, encoding="utf-8", errors="replace")
        return (p.stdout.strip() or p.stderr.strip())  # java -version พิมพ์ลง stderr
    except OSError:
        return ""


def git_state():
    """git HEAD + sha256 ของ `git diff HEAD` (การเปลี่ยนแปลงใน working tree ที่ยังไม่ commit) — คำสั่งอ่านอย่างเดียว"""
    head = subprocess.run(["git", "rev-parse", "HEAD"], cwd=REPO, capture_output=True, text=True).stdout.strip()
    diff = subprocess.run(["git", "diff", "HEAD", "--binary"], cwd=REPO, capture_output=True).stdout
    files = subprocess.run(["git", "diff", "HEAD", "--name-only"], cwd=REPO, capture_output=True, text=True).stdout.split()
    return {"git_head": head, "git_diff_sha256": hashlib.sha256(diff).hexdigest(), "git_diff_files": len(files)}


def write_env(path, models):
    """ฮาร์ดแวร์/เวอร์ชันที่ใช้รัน — ใส่ในข้อควรระวังของ summary.md"""
    gpu = _cmd(["nvidia-smi", "--query-gpu=name,memory.total,driver_version", "--format=csv,noheader"])
    cpu = _cmd(["powershell", "-NoProfile", "-c", "(Get-CimInstance Win32_Processor).Name"]) if os.name == "nt" else ""
    ram = _cmd(["powershell", "-NoProfile", "-c",
                "[math]::Round((Get-CimInstance Win32_ComputerSystem).TotalPhysicalMemory/1GB,1)"]) if os.name == "nt" else ""
    listing = {line.split()[0]: line.split()[1] for line in _cmd(["ollama", "list"]).splitlines()[1:] if line.strip()}
    env = {"hardware": f"GPU {gpu or '-'} · CPU {cpu or '-'} · RAM {ram or '-'} GB",
           "ollama": _cmd(["ollama", "--version"]).splitlines()[-1] if _cmd(["ollama", "--version"]) else "-",
           "models": [{**m, "ollama_id": listing.get(m["name"])} for m in models],
           "java": _cmd(["java", "-version"]).splitlines()[0] if _cmd(["java", "-version"]) else "-"}
    Path(path).write_text(json.dumps(env, ensure_ascii=False, indent=2), encoding="utf-8")


def run_java(cp, extra):
    cmd = ["java", "-Dstdout.encoding=UTF-8", "-Dfile.encoding=UTF-8", "-cp", cp, "llmeval.LlmEvalRunner", *extra]
    # cwd = backend/ เหมือนตอนรัน backend จริง: spring.config.import=optional:file:../.env อ่าน DB credentials เอง
    # (harness ไม่เปิดอ่าน .env เอง และไม่พิมพ์ค่าใด ๆ จากไฟล์นั้น)
    return subprocess.run(cmd, cwd=BACKEND).returncode


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--models", default=str(HERE / "models.json"))
    ap.add_argument("--questions", default=str(HERE / "questions.json"))
    ap.add_argument("--out", default=str(HERE / "results" / "runs.jsonl"))
    ap.add_argument("--rounds", type=int, default=3)
    ap.add_argument("--only", default=None, help="comma-separated question ids, e.g. Q01,M01")
    ap.add_argument("--run-id", default=dt.datetime.now().strftime("run-%Y%m%d-%H%M%S"))
    ap.add_argument("--list-brands", action="store_true")
    a = ap.parse_args()
    # runner ทำงานที่ cwd=backend/ จึงต้องส่ง path แบบเต็มเสมอ
    a.out = str(Path(a.out).resolve())
    a.questions = str(Path(a.questions).resolve())

    models = json.loads(Path(a.models).read_text(encoding="utf-8"))["models"]
    missing = [m["name"] for m in models if m["name"] not in available_models()]
    if missing:
        sys.exit(f"models not found in `ollama list`: {missing} — pull them yourself first (this tool never pulls)")

    cp = compile_runner(build_classpath())
    if a.list_brands:
        sys.exit(run_java(cp, ["--list-brands", "--model", models[0]["name"]]))

    Path(a.out).parent.mkdir(parents=True, exist_ok=True)
    write_env(Path(a.out).parent / "env.json", models)
    git = git_state()
    print(f"git HEAD {git['git_head'][:7]} · working-tree diff sha256 {git['git_diff_sha256'][:12]} "
          f"({git['git_diff_files']} files)", flush=True)
    for m in models:
        for other in loaded_models():
            stop_model(other)
        extra = ["--model", m["name"], "--think", str(m.get("think", False)).lower(), "--label", m.get("label", ""),
                 "--questions", a.questions, "--out", a.out, "--rounds", str(a.rounds), "--run-id", a.run_id,
                 "--brands-out", str(Path(a.out).parent / "brands.txt"),
                 "--git-head", git["git_head"], "--git-diff-sha256", git["git_diff_sha256"]]
        if a.only:
            extra += ["--only", a.only]
        print(f"=== {m['name']} (run_id={a.run_id})", flush=True)
        code = run_java(cp, extra)
        stop_model(m["name"])
        if code != 0:
            sys.exit(f"runner failed for {m['name']} (exit {code})")


if __name__ == "__main__":
    main()

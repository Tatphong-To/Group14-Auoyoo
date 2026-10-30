#!/usr/bin/env sh
# สร้าง .env สำหรับ docker-compose.yml บน VPS
#   - สุ่มรหัสผ่าน DB, JWT_SECRET, PASSWORD_RESET_CODE_SECRET ให้เอง
#   - ถามเฉพาะค่าที่ต้องกรอกเอง: โดเมน, IMAGE_PREFIX (เจ้าของ image บน GHCR), SMTP (Gmail + App Password)
#     และ Cloudinary (cloud name / api key / api secret — Enter ข้ามได้ = ปิดการอัปโหลดรูปโปรไฟล์)
# ใช้: sh deploy/make-env.sh            (เขียน .env ที่ root ของ repo)
#      ENV_FILE=/path/.env sh deploy/make-env.sh
# ข้ามคำถามได้ด้วยการตั้ง env ไว้ก่อน เช่น DOMAIN=example.com IMAGE_PREFIX=myuser MAIL_USERNAME=... MAIL_PASSWORD=...
# มี .env อยู่แล้วจะไม่เขียนทับ (FORCE=1 = เขียนทับ — รหัสผ่าน DB ใหม่จะใช้กับ volume เดิมไม่ได้!)
set -eu

SCRIPT_DIR=$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)
ENV_FILE=${ENV_FILE:-"$SCRIPT_DIR/../.env"}

if [ -e "$ENV_FILE" ] && [ "${FORCE:-0}" != "1" ]; then
  echo "มี $ENV_FILE อยู่แล้ว — ไม่เขียนทับ (ลบเอง หรือ FORCE=1 ถ้าแน่ใจ: DB เดิมจะใช้รหัสผ่านใหม่ไม่ได้)" >&2
  exit 1
fi

rand_hex() {
  if command -v openssl >/dev/null 2>&1; then
    openssl rand -hex "$1"
  else
    head -c "$1" /dev/urandom | od -An -tx1 | tr -d ' \n'
  fi
}

ask() { # ask <ชื่อตัวแปร> <ข้อความ> [silent]
  eval "current=\${$1:-}"
  if [ -n "$current" ]; then return; fi
  if [ "${3:-}" = "silent" ]; then
    printf '%s: ' "$2" >&2; stty -echo 2>/dev/null || true
    IFS= read -r value || value=; stty echo 2>/dev/null || true; echo >&2
  else
    printf '%s: ' "$2" >&2; IFS= read -r value || value=
  fi
  eval "$1=\$value"
}

ask DOMAIN "โดเมนของเว็บ (เช่น example.com — ไม่ต้องใส่ https://)"
ask IMAGE_PREFIX "IMAGE_PREFIX: เจ้าของ image บน GHCR (user/org ตัวพิมพ์เล็ก)"
ask MAIL_USERNAME "SMTP: Gmail ที่ใช้ส่งอีเมล"
ask MAIL_PASSWORD "SMTP: Gmail App Password 16 หลัก (ไม่แสดงตอนพิมพ์)" silent

# Cloudinary (ไม่บังคับ) — ตั้ง CLOUDINARY_URL มาเองแล้วจะไม่ถาม; cloud name ว่าง = ข้ามทั้งหมด
if [ -z "${CLOUDINARY_URL:-}" ]; then
  ask CLOUDINARY_CLOUD_NAME "Cloudinary cloud name (Enter = ข้าม, ปิดการอัปโหลดรูปโปรไฟล์)"
  if [ -n "$CLOUDINARY_CLOUD_NAME" ]; then
    ask CLOUDINARY_API_KEY "Cloudinary API key"
    ask CLOUDINARY_API_SECRET "Cloudinary API secret (ไม่แสดงตอนพิมพ์)" silent
    [ -n "$CLOUDINARY_API_KEY" ] && [ -n "$CLOUDINARY_API_SECRET" ] \
      || { echo "ใส่ cloud name แล้วต้องใส่ API key และ API secret ด้วย (หรือเว้น cloud name ว่างเพื่อข้าม)" >&2; exit 1; }
    CLOUDINARY_URL="cloudinary://$CLOUDINARY_API_KEY:$CLOUDINARY_API_SECRET@$CLOUDINARY_CLOUD_NAME"
  fi
fi

DOMAIN=$(printf '%s' "$DOMAIN" | tr '[:upper:]' '[:lower:]' | sed -e 's#^https\{0,1\}://##' -e 's#/*$##')
IMAGE_PREFIX=$(printf '%s' "$IMAGE_PREFIX" | tr '[:upper:]' '[:lower:]')
MAIL_PASSWORD=$(printf '%s' "$MAIL_PASSWORD" | tr -d ' ')   # Google แสดง App Password แบบเว้นวรรคทุก 4 ตัว

[ -n "$DOMAIN" ] || { echo "ต้องใส่โดเมน" >&2; exit 1; }
[ -n "$IMAGE_PREFIX" ] || { echo "ต้องใส่ IMAGE_PREFIX" >&2; exit 1; }
[ -n "$MAIL_USERNAME" ] && [ -n "$MAIL_PASSWORD" ] || echo "คำเตือน: ไม่ได้ใส่ SMTP — ลืมรหัสผ่าน/อีเมลแจ้งเตือนจะส่งไม่ได้ (แก้ใน .env ทีหลังได้)" >&2

# สุ่มก่อนเขียนไฟล์ แล้วตรวจความยาว — $(...) ที่ล้มกลาง heredoc จะไม่ทำให้ set -e หยุด ได้ค่าว่างเงียบ ๆ
DB_PASSWORD=$(rand_hex 24)
JWT_SECRET=$(rand_hex 48)
PASSWORD_RESET_CODE_SECRET=$(rand_hex 48)
[ ${#DB_PASSWORD} -eq 48 ] && [ ${#JWT_SECRET} -eq 96 ] && [ ${#PASSWORD_RESET_CODE_SECRET} -eq 96 ] \
  || { echo "สุ่มรหัสผ่านไม่สำเร็จ (ต้องมี openssl หรือ /dev/urandom)" >&2; exit 1; }

umask 077
cat > "$ENV_FILE" <<ENV
# สร้างโดย deploy/make-env.sh เมื่อ $(date -u +%Y-%m-%dT%H:%M:%SZ) — ห้าม commit
IMAGE_PREFIX=$IMAGE_PREFIX
# latest = ตัวล่าสุดจาก deploy.yml | rollback ชั่วคราว: sha-<7 ตัวแรกของ commit> (แล้วอย่าลืมเปลี่ยนกลับ)
IMAGE_TAG=latest
APP_PORT=${APP_PORT:-8088}

DB_NAME=auoyoo
DB_USER=auoyoo
DB_PASSWORD=$DB_PASSWORD

JWT_SECRET=$JWT_SECRET
PASSWORD_RESET_CODE_SECRET=$PASSWORD_RESET_CODE_SECRET

FRONTEND_URL=https://$DOMAIN
CONTACT_EMAIL=${CONTACT_EMAIL:-}

MAIL_USERNAME=$MAIL_USERNAME
MAIL_PASSWORD=$MAIL_PASSWORD

# เข้าสู่ระบบด้วย Google (ว่าง = ซ่อนปุ่ม) — OAuth client ชนิด Web application, Authorized JavaScript origins: https://$DOMAIN
GOOGLE_CLIENT_ID=${GOOGLE_CLIENT_ID:-}
GOOGLE_CLIENT_SECRET=${GOOGLE_CLIENT_SECRET:-}

# รูปโปรไฟล์: cloudinary://<api_key>:<api_secret>@<cloud_name> (ว่าง = ปิดการอัปโหลดรูป) — docker-compose.yml ส่งต่อให้ backend
CLOUDINARY_URL=${CLOUDINARY_URL:-}

# AI แนะนำสินค้า (Ollama) — ปิดไว้ เปิดเมื่อมี Ollama ที่ backend เข้าถึงได้
# Ollama เครื่องอื่นผ่าน Tailscale: OLLAMA_BASE_URL=http://100.x.y.z:11434 แล้ว LLM_ENABLED=true (แก้ไฟล์นี้ด้วย nano แล้ว docker compose up -d backend)
LLM_ENABLED=${LLM_ENABLED:-false}
OLLAMA_BASE_URL=${OLLAMA_BASE_URL:-http://host.docker.internal:11434}
OLLAMA_MODEL=${OLLAMA_MODEL:-qwen3.5:9b}
OLLAMA_CONNECT_TIMEOUT_MS=${OLLAMA_CONNECT_TIMEOUT_MS:-3000}
OLLAMA_TIMEOUT_MS=${OLLAMA_TIMEOUT_MS:-120000}
ENV
chmod 600 "$ENV_FILE"
echo "เขียน $ENV_FILE แล้ว (สิทธิ์ 600) — ต่อไป: docker compose pull && docker compose up -d" >&2

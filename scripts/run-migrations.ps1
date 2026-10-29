<#
.SYNOPSIS
  รัน database/migrations/*.sql ทั้งหมดตามลำดับชื่อไฟล์ ข้ามตัวที่เคยรันแล้ว แล้วรัน backfill_brands.py ต่อท้ายถ้ายังไม่เคยรัน

.DESCRIPTION
  - อ่านค่า DB จาก .env ที่ root ของโปรเจกต์ (DB_USER, DB_NAME — ไฟล์เดียวกับที่ docker-compose ใช้)
  - รัน psql ในคอนเทนเนอร์ Postgres (ค่าเริ่มต้น itproject_db) ไม่ต้องติดตั้ง psql ในเครื่อง
  - จดชื่อไฟล์ที่รันสำเร็จไว้ในตาราง schema_migrations -> รันสคริปต์ซ้ำได้ ตัวที่รันแล้วจะถูกข้าม
    DB เก่าที่เคยรัน migration ด้วยมือมาก่อน (ยังไม่มีตาราง schema_migrations) สคริปต์จะรันทุกไฟล์อีกรอบ
    ซึ่งปลอดภัย เพราะทุก migration เขียนให้รันซ้ำได้ (รอบสองไม่มีอะไรเปลี่ยน) แล้วจดไว้
  - migration ล้ม = หยุดทันที ไม่จดไฟล์นั้น (แก้แล้วรันสคริปต์ใหม่ได้เลย)
  - backfill_brands.py (เติม products.display_brand ให้สินค้าเดิม) รันเมื่อยังไม่เคยรัน หรือยังมีสินค้าที่ display_brand ว่าง

.PARAMETER Container
  ชื่อคอนเทนเนอร์ Postgres (ค่าเริ่มต้น itproject_db ตาม docker-compose.dev.yml)

.PARAMETER Database
  ชื่อ database (ค่าเริ่มต้น DB_NAME จาก .env) — ใช้ทดสอบกับ database ชั่วคราวได้

.PARAMETER DryRun
  แสดงรายการที่จะรันอย่างเดียว ไม่แก้ DB

.PARAMETER Reapply
  ชื่อไฟล์ migration ที่ต้องการรันซ้ำแม้เคยรันแล้ว เช่น -Reapply 015_fix_misclassified_products.sql
  (เช่น import สินค้าใหม่จาก Excel ชุดเก่าหลังจากรัน 015 ไปแล้ว)

.PARAMETER SkipBackfill
  ไม่รัน backfill_brands.py

.EXAMPLE
  powershell -ExecutionPolicy Bypass -File scripts/run-migrations.ps1
#>
param(
    [string]$Container = 'itproject_db',
    [string]$Database = '',
    [switch]$DryRun,
    [string[]]$Reapply = @(),
    [switch]$SkipBackfill
)

# ตรวจผลคำสั่ง docker/psql เองด้วย $LASTEXITCODE — 'Stop' ใน PowerShell 5.1 ทำให้ข้อความ stderr ของ native command กลายเป็น error
$ErrorActionPreference = 'Continue'
[Console]::OutputEncoding = [System.Text.Encoding]::UTF8

$root = Split-Path -Parent $PSScriptRoot
$migrationsDir = Join-Path $root 'database\migrations'
$envFile = Join-Path $root '.env'

function Fail([string]$message) {
    Write-Host "✘ $message" -ForegroundColor Red
    exit 1
}

# ---------- ค่า DB จาก .env ----------
if (-not (Test-Path $envFile)) { Fail "ไม่พบไฟล์ .env ที่ $root (คัดลอกจากเพื่อนในทีม หรือรัน scraper/processing/setup_db.py ครั้งแรกเพื่อสร้าง)" }
$envValues = @{}
Get-Content -Encoding UTF8 $envFile | ForEach-Object {
    if ($_ -match '^\s*([^#][^=]*)=(.*)$') { $envValues[$matches[1].Trim()] = $matches[2].Trim().Trim('"') }
}
$dbUser = $envValues['DB_USER']
$dbName = if ($Database) { $Database } else { $envValues['DB_NAME'] }
if (-not $dbUser -or -not $dbName) { Fail '.env ต้องมี DB_USER และ DB_NAME' }

# ---------- คอนเทนเนอร์ ----------
if (-not (Get-Command docker -ErrorAction SilentlyContinue)) { Fail 'ไม่พบคำสั่ง docker — ติดตั้ง/เปิด Docker Desktop ก่อน' }
$running = docker ps --filter "name=^$Container$" --format '{{.Names}}' 2>$null
if ($running -ne $Container) { Fail "คอนเทนเนอร์ $Container ไม่ได้รันอยู่ — รัน 'docker compose -f docker-compose.dev.yml up -d db' ก่อน" }

function Invoke-Psql([string]$sql) {
    $out = docker exec -e PGOPTIONS=--client-min-messages=warning $Container psql -U $dbUser -d $dbName -v ON_ERROR_STOP=1 -At -c $sql 2>&1
    if ($LASTEXITCODE -ne 0) { Fail "psql ล้ม: $out" }
    return $out
}

function Invoke-PsqlFile([string]$path) {
    # คัดลอกไฟล์เข้าไปในคอนเทนเนอร์แล้วรัน (ไม่ส่งผ่าน pipe ของ PowerShell — ภาษาไทยในไฟล์จะเพี้ยน)
    $remote = '/tmp/run-migration.sql'
    docker cp $path "${Container}:$remote" | Out-Null
    if ($LASTEXITCODE -ne 0) { Fail "คัดลอก $path เข้าคอนเทนเนอร์ไม่ได้" }
    $out = docker exec -e PGOPTIONS=--client-min-messages=warning $Container psql -U $dbUser -d $dbName -v ON_ERROR_STOP=1 -q -f $remote 2>&1
    $code = $LASTEXITCODE
    docker exec $Container rm -f $remote | Out-Null
    return @{ Code = $code; Output = ($out | Out-String).Trim() }
}

# ---------- ตารางจดว่า migration ไหนรันแล้ว ----------
if (-not $DryRun) {
    Invoke-Psql 'CREATE TABLE IF NOT EXISTS schema_migrations (filename TEXT PRIMARY KEY, applied_at TIMESTAMPTZ NOT NULL DEFAULT NOW())' | Out-Null
}
$hasTable = (Invoke-Psql "SELECT to_regclass('public.schema_migrations') IS NOT NULL") -eq 't'
$applied = @()
if ($hasTable) { $applied = @(Invoke-Psql 'SELECT filename FROM schema_migrations') }

$files = Get-ChildItem -Path $migrationsDir -Filter '*.sql' | Sort-Object Name
$pending = @($files | Where-Object { ($applied -notcontains $_.Name) -or ($Reapply -contains $_.Name) })

Write-Host "Migration ทั้งหมด $($files.Count) ไฟล์ | รันแล้ว $(@($applied | Where-Object { $_ -like '*.sql' }).Count) | จะรัน $($pending.Count)"
foreach ($f in $pending) {
    if ($DryRun) { Write-Host "  • $($f.Name) (ยังไม่ได้รัน)"; continue }
    $result = Invoke-PsqlFile $f.FullName
    if ($result.Code -ne 0) { Fail "$($f.Name) ล้ม — หยุดที่ไฟล์นี้ (ไม่ได้จดว่ารันแล้ว)`n$($result.Output)" }
    Invoke-Psql "INSERT INTO schema_migrations (filename) VALUES ('$($f.Name)') ON CONFLICT (filename) DO UPDATE SET applied_at = NOW()" | Out-Null
    Write-Host "  ✔ $($f.Name)" -ForegroundColor Green
}

# ---------- backfill display_brand ----------
if ($SkipBackfill) { Write-Host 'ข้าม backfill_brands.py (-SkipBackfill)'; exit 0 }
$backfillDone = $hasTable -and ((Invoke-Psql "SELECT EXISTS (SELECT 1 FROM schema_migrations WHERE filename = 'backfill_brands.py')") -eq 't')
$hasColumn = (Invoke-Psql "SELECT EXISTS (SELECT 1 FROM information_schema.columns WHERE table_name = 'products' AND column_name = 'display_brand')") -eq 't'
$missing = 0
if ($hasColumn) { $missing = [int](Invoke-Psql 'SELECT COUNT(*) FROM products WHERE display_brand IS NULL') }

if ($backfillDone -and $missing -eq 0) {
    Write-Host 'backfill_brands.py เคยรันแล้ว — ข้าม'
    exit 0
}
if ($DryRun) {
    Write-Host "  • backfill_brands.py (สินค้าที่ display_brand ยังว่าง $missing ชิ้น)"
    exit 0
}

$processingDir = Join-Path $root 'scraper\processing'
$venvPython = Join-Path $root 'scraper\.venv\Scripts\python.exe'
if (Test-Path $venvPython) { $python = @($venvPython) }
elseif (Get-Command py -ErrorAction SilentlyContinue) { $python = @('py', '-3') }
elseif (Get-Command python -ErrorAction SilentlyContinue) { $python = @('python') }
else { Fail 'ไม่พบ Python — ติดตั้ง Python 3 แล้ว pip install -r scraper/requirements.txt' }

Write-Host "รัน backfill_brands.py (สินค้าที่ display_brand ยังว่าง $missing ชิ้น) ..."
Push-Location $processingDir
try {
    $env:PYTHONIOENCODING = 'utf-8'
    # backfill อ่าน .env เอง — ส่ง database ที่รันอยู่ไปด้วย (load_dotenv ไม่ทับตัวแปรที่ตั้งไว้แล้ว)
    $env:DB_NAME = $dbName
    $exe = $python[0]
    $pyArgs = @($python | Select-Object -Skip 1) + @('backfill_brands.py')
    & $exe @pyArgs
    $code = $LASTEXITCODE
}
finally { Pop-Location }
if ($code -ne 0) { Fail 'backfill_brands.py ล้ม (ขาด package? รัน pip install -r scraper/requirements.txt)' }
Invoke-Psql "INSERT INTO schema_migrations (filename) VALUES ('backfill_brands.py') ON CONFLICT (filename) DO UPDATE SET applied_at = NOW()" | Out-Null
Write-Host '  ✔ backfill_brands.py' -ForegroundColor Green
Write-Host 'เสร็จ — DB เป็นเวอร์ชันล่าสุดแล้ว'

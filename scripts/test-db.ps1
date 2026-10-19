# Test DB แยกสำหรับ automated test (TEST ONLY) — database/test/docker-compose.test.yml
#   .\scripts\test-db.ps1 -Action up -Mode empty          เปิด test DB เปล่า (ตรวจโครงสร้าง)
#   .\scripts\test-db.ps1 -Action up -Mode seeded         เปิด test DB พร้อมข้อมูลจาก database/test/seed (สร้างใน Phase 2C)
#   .\scripts\test-db.ps1 -Action up -Fixture bad-mode    เปิดด้วย fixture ที่ init ต้องล้ม (Phase 2B)
#   .\scripts\test-db.ps1 -Action status | verify | down
#
# ความปลอดภัย:
#   - ใช้ project 'auoyoo-test' + ไฟล์ compose ของ test เท่านั้น (ใส่ -p/-f ให้ทุกคำสั่ง ไม่อ่าน docker-compose.yml หลัก)
#   - ไม่มี -v, --remove-orphans, prune — ไม่แตะ itproject_db หรือ volume เดิม
#   - ข้อมูลอยู่บน tmpfs: down = ข้อมูลหาย (ไม่ต้องลบ volume)
param(
    [Parameter(Mandatory = $true)]
    [ValidateSet('up', 'status', 'verify', 'down')]
    [string]$Action,

    [ValidateSet('empty', 'seeded')]
    [string]$Mode,

    [ValidateSet('bad-mode', 'no-mode', 'seeded-no-dump', 'bom-mode', 'bad-expected', 'missing-expected-row', 'seeded-synthetic')]
    [string]$Fixture
)

$ErrorActionPreference = 'Stop'
[Console]::OutputEncoding = [System.Text.Encoding]::UTF8

$Project = 'auoyoo-test'
$Container = 'itproject_test_db'
$Root = Split-Path -Parent $PSScriptRoot
$TestDir = Join-Path $Root 'database\test'
$ComposeFile = Join-Path $TestDir 'docker-compose.test.yml'

function Fail([string]$message) {
    Write-Host "STOP: $message" -ForegroundColor Red
    exit 1
}

function Invoke-TestCompose([string[]]$composeArgs) {
    & docker compose -p $Project -f $ComposeFile @composeArgs
    if ($LASTEXITCODE -ne 0) { Fail "docker compose $($composeArgs -join ' ') ล้ม (exit $LASTEXITCODE)" }
}

if (-not (Test-Path $ComposeFile)) { Fail "ไม่พบ $ComposeFile" }

# โฟลเดอร์ seed (compose บังคับให้ตั้ง AUOYOO_SEED_DIR — คำสั่งอื่นนอกจาก up ใช้ seed-empty เพื่อให้ interpolate ผ่าน)
if ($Action -eq 'up') {
    if (($Mode -and $Fixture) -or (-not $Mode -and -not $Fixture)) { Fail 'up ต้องระบุ -Mode หรือ -Fixture อย่างใดอย่างหนึ่ง' }
    if ($Fixture) {
        $SeedDir = Join-Path $TestDir "fixtures\$Fixture"
    } elseif ($Mode -eq 'seeded') {
        $SeedDir = Join-Path $TestDir 'seed'
    } else {
        $SeedDir = Join-Path $TestDir 'seed-empty'
    }
} else {
    $SeedDir = Join-Path $TestDir 'seed-empty'
}
if (-not (Test-Path $SeedDir -PathType Container)) { Fail "ไม่พบโฟลเดอร์ seed: $SeedDir" }
$env:AUOYOO_SEED_DIR = $SeedDir

switch ($Action) {
    'up' {
        Write-Host "เปิด test DB ($Project) ด้วย seed: $SeedDir" -ForegroundColor Cyan
        Invoke-TestCompose @('up', '-d', '--wait')
        Invoke-TestCompose @('ps')
    }
    'status' {
        Invoke-TestCompose @('ps', '-a')
    }
    'verify' {
        # อ่านอย่างเดียว: ตัวตนของ test DB จาก marker (รันใน test container เท่านั้น)
        & docker exec $Container psql -U auoyoo_test -d auoyoo_test -At -c "SELECT current_database(), current_setting('cluster_name'), seed_mode FROM public.auoyoo_test_marker"
        if ($LASTEXITCODE -ne 0) { Fail 'ตรวจ marker ไม่สำเร็จ' }
    }
    'down' {
        # ไม่มี -v / --remove-orphans: ลบเฉพาะ container ของ project auoyoo-test (ข้อมูลบน tmpfs หายไปเอง)
        Invoke-TestCompose @('down')
    }
}

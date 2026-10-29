# สแกนโปรเจกต์ด้วย SonarQube พร้อม coverage — รันจากที่ไหนก็ได้:
#   .\scripts\sonar-scan.ps1              รันเทสต์ backend + frontend + scraper (เก็บ coverage) แล้วสแกน
#   .\scripts\sonar-scan.ps1 -SkipTests   สแกนอย่างเดียว (ใช้ผลเทสต์/coverage ครั้งล่าสุด)
#
# ต้องมี:
#   - SonarQube ที่ http://localhost:9000 (docker start sonarqube)
#   - ฐานข้อมูลของโปรเจกต์เปิดอยู่ (docker compose -f docker-compose.dev.yml up -d db) — เทสต์ backend บางตัวต่อ DB
#   - token แบบ Global Analysis Token ในตัวแปร SONAR_TOKEN (ของ terminal นี้ หรือของ Windows User)
param(
    [switch]$SkipTests
)

$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot

$token = $env:SONAR_TOKEN
if (-not $token) { $token = [Environment]::GetEnvironmentVariable('SONAR_TOKEN', 'User') }
if (-not $token) { throw 'ไม่พบ SONAR_TOKEN — สร้าง token ใน SonarQube (My Account > Security) แล้วตั้งตัวแปร SONAR_TOKEN' }

if (-not $SkipTests) {
    Write-Host '== backend: เทสต์ + JaCoCo coverage' -ForegroundColor Cyan
    Push-Location (Join-Path $root 'backend')
    try {
        & .\mvnw.cmd -q clean test
        if ($LASTEXITCODE -ne 0) { throw "เทสต์ backend ไม่ผ่าน (exit $LASTEXITCODE)" }
    } finally { Pop-Location }

    Write-Host '== frontend: เทสต์ + lcov coverage' -ForegroundColor Cyan
    Push-Location (Join-Path $root 'frontend')
    try {
        & npx ng test --watch=false --browsers=ChromeHeadless --code-coverage
        if ($LASTEXITCODE -ne 0) { throw "เทสต์ frontend ไม่ผ่าน (exit $LASTEXITCODE)" }
    } finally { Pop-Location }

    Write-Host '== scraper: เทสต์ + coverage.py' -ForegroundColor Cyan
    $py = Join-Path $root 'scraper\.venv\Scripts\python.exe'
    Push-Location $root
    try {
        & $py -m coverage --version *> $null
        if ($LASTEXITCODE -ne 0) { throw 'ยังไม่มี coverage ใน scraper\.venv — รัน: scraper\.venv\Scripts\python -m pip install -r scraper\requirements-dev.txt' }
        & $py -m coverage run --rcfile=scraper/.coveragerc -m unittest discover -s scraper/tests -t scraper
        if ($LASTEXITCODE -ne 0) { throw "เทสต์ scraper ไม่ผ่าน (exit $LASTEXITCODE)" }
        & $py -m coverage xml --rcfile=scraper/.coveragerc
        if ($LASTEXITCODE -ne 0) { throw "สร้าง scraper/coverage.xml ไม่สำเร็จ (exit $LASTEXITCODE)" }
    } finally { Pop-Location }
}

# path ใน lcov.info บน Windows เป็น "frontend\src\..." -> เปลี่ยนเป็น "/" ให้ scanner (Linux ใน Docker) หาไฟล์เจอ
$lcov = Join-Path $root 'frontend\coverage\frontend\lcov.info'
if (Test-Path $lcov) {
    $lines = [IO.File]::ReadAllLines($lcov) | ForEach-Object {
        if ($_.StartsWith('SF:')) { $_.Replace('\', '/') } else { $_ }
    }
    [IO.File]::WriteAllLines($lcov, [string[]]$lines, (New-Object Text.UTF8Encoding $false))
} else {
    Write-Warning 'ไม่พบ frontend coverage (lcov.info) — coverage ของ frontend จะเป็น 0%'
}
if (-not (Test-Path (Join-Path $root 'backend\target\site\jacoco\jacoco.xml'))) {
    Write-Warning 'ไม่พบ backend coverage (jacoco.xml) — coverage ของ backend จะเป็น 0%'
}
if (-not (Test-Path (Join-Path $root 'scraper\coverage.xml'))) {
    Write-Warning 'ไม่พบ scraper coverage (coverage.xml) — coverage ของ scraper จะเป็น 0%'
}

Write-Host '== สแกนด้วย SonarScanner' -ForegroundColor Cyan
docker run --rm --memory=8g `
    -e SONAR_HOST_URL='http://host.docker.internal:9000' `
    -e "SONAR_TOKEN=$token" `
    -v "${root}:/usr/src" `
    sonarsource/sonar-scanner-cli
if ($LASTEXITCODE -ne 0) { throw "สแกนไม่สำเร็จ (exit $LASTEXITCODE)" }
Write-Host 'เสร็จแล้ว ดูผลที่ http://localhost:9000/dashboard?id=auoyoo' -ForegroundColor Green

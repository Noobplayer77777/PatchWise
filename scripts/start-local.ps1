$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot
Set-Location $root

docker compose -f infra/compose.yml up -d --wait

$java21 = 'C:\Program Files\Eclipse Adoptium\jdk-21.0.12.101-hotspot'
if (Test-Path $java21) { $env:JAVA_HOME = $java21 }

Start-Process -FilePath 'cmd.exe' -ArgumentList '/c cd backend && .\mvnw.cmd spring-boot:run' -WindowStyle Normal
Start-Process -FilePath 'cmd.exe' -ArgumentList '/c cd frontend && pnpm dev' -WindowStyle Normal

Write-Output 'PATCHWISE started: backend http://localhost:8080, frontend http://localhost:5173'

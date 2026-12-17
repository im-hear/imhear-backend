param([ValidateSet('Start', 'Test', 'Run')][string]$Action = 'Start')
$ErrorActionPreference = 'Stop'
$repoPath = Split-Path $PSScriptRoot -Parent
Push-Location $repoPath
try {
    if (-not (Test-Path -LiteralPath '.env.auth.local')) {
        $settings = @(
            'MEMBER_ENABLED=true',
            "MEMBER_DB_PASSWORD=$([Guid]::NewGuid().ToString('N'))",
            "MEMBER_MYSQL_ROOT_PASSWORD=$([Guid]::NewGuid().ToString('N'))",
            "MEMBER_REDIS_PASSWORD=$([Guid]::NewGuid().ToString('N'))",
            'MEMBER_MAIL_PORT=11035', 'MEMBER_MAIL_STARTTLS=false', 'MEMBER_COOKIE_SECURE=false'
        )
        Set-Content -LiteralPath '.env.auth.local' -Value $settings -Encoding utf8
    }
    Get-Content -LiteralPath '.env.auth.local' | ForEach-Object {
        if ($_ -match '^([^#=]+)=(.*)$') {
            [Environment]::SetEnvironmentVariable($Matches[1], $Matches[2], 'Process')
        }
    }
    if ($Action -eq 'Start') {
        docker compose --env-file .env.auth.local -f compose.auth.yaml up -d --wait --wait-timeout 120
        if ($LASTEXITCODE -ne 0) { throw '회원 로컬 인프라 시작 실패' }
        Write-Host '회원 MySQL 13316, Redis 16389, Mailpit http://127.0.0.1:18035'
    } elseif ($Action -eq 'Test') {
        $env:MYSQL_PWD = $env:MEMBER_MYSQL_ROOT_PASSWORD
        try {
            "CREATE DATABASE IF NOT EXISTS imhear_member_test CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci; GRANT ALL ON imhear_member_test.* TO 'imhear_member'@'%';" |
                docker exec -i -e MYSQL_PWD imhear-auth-mysql-1 mysql -uroot
            if ($LASTEXITCODE -ne 0) { throw '회원 테스트 DB 준비 실패. Start 후 다시 실행하세요.' }
        } finally { Remove-Item Env:MYSQL_PWD -ErrorAction SilentlyContinue }
        $env:MEMBER_INTEGRATION = 'true'
        $env:MEMBER_ENABLED = 'false'
        & .\mvnw.cmd -B -ntp verify
        if ($LASTEXITCODE -ne 0) { throw '회원 테스트 실패' }
    } else {
        $env:MEMBER_ENABLED = 'true'
        & .\mvnw.cmd spring-boot:run
        if ($LASTEXITCODE -ne 0) { throw '회원 서버 실행 실패' }
    }
} finally { Pop-Location }

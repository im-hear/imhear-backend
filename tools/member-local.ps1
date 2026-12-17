param([ValidateSet('Start', 'Test', 'Run', 'RunE2e')][string]$Action = 'Start', [switch]$Mailpit)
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
    $memberRootPassword = $null
    Get-Content -LiteralPath '.env.auth.local' | ForEach-Object {
        if ($_ -match '^([^#=]+)=(.*)$') {
            if ($Matches[1] -eq 'MEMBER_MYSQL_ROOT_PASSWORD') { $memberRootPassword = $Matches[2] }
            else { [Environment]::SetEnvironmentVariable($Matches[1], $Matches[2], 'Process') }
        }
    }
    if ($Mailpit -or $Action -eq 'RunE2e') {
        $env:MEMBER_MAIL_HOST = '127.0.0.1'
        $env:MEMBER_MAIL_PORT = '11035'
        $env:MEMBER_MAIL_USERNAME = ''
        $env:MEMBER_MAIL_PASSWORD = ''
        $env:MEMBER_MAIL_FROM = 'no-reply@imhear.local'
        $env:MEMBER_MAIL_STARTTLS = 'false'
    }
    if ($Action -in @('Start', 'Run', 'RunE2e')) {
        $privateKeyPath = Join-Path $repoPath 'var/auth-keys/private.pem'
        $publicKeyPath = Join-Path $repoPath 'var/auth-keys/public.json'
        if (-not $env:MEMBER_JWT_PRIVATE_KEY_FILE -and -not $env:MEMBER_JWT_PUBLIC_JWKS_FILE) {
            if (-not (Test-Path -LiteralPath $privateKeyPath) -and -not (Test-Path -LiteralPath $publicKeyPath)) {
                $javaCommand = if ($env:JAVA_HOME) { Join-Path $env:JAVA_HOME 'bin/java' } else { 'java' }
                & $javaCommand tools/GenerateMemberJwtKeys.java var/auth-keys local-active
                if ($LASTEXITCODE -ne 0) { throw 'JWT 로컬 키 생성 실패' }
            }
            if (-not (Test-Path -LiteralPath $privateKeyPath) -or -not (Test-Path -LiteralPath $publicKeyPath)) {
                throw 'JWT 키 파일 일부가 없습니다. 기존 키는 덮어쓰지 않습니다.'
            }
            $env:MEMBER_JWT_PRIVATE_KEY_FILE = $privateKeyPath
            $env:MEMBER_JWT_PUBLIC_JWKS_FILE = $publicKeyPath
            $env:MEMBER_JWT_KEY_ID = 'local-active'
        }
    }
    if ($Action -eq 'RunE2e') {
        # 가상 인증기의 계정·요청 제한은 일반 로컬 실행과 분리한다. 외부 SMTP를 사용하지 않는다.
        $env:MYSQL_PWD = $memberRootPassword
        try {
            "CREATE DATABASE IF NOT EXISTS imhear_member_test CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci; GRANT ALL ON imhear_member_test.* TO 'imhear_member'@'%';" |
                docker exec -i -e MYSQL_PWD imhear-auth-mysql-1 mysql -uroot
            if ($LASTEXITCODE -ne 0) { throw '회원 E2E DB 준비 실패. Start 후 다시 실행하세요.' }
        } finally { Remove-Item Env:MYSQL_PWD -ErrorAction SilentlyContinue }
        $env:MEMBER_DB_URL = 'jdbc:mysql://127.0.0.1:13316/imhear_member_test'
        $env:MEMBER_REDIS_DATABASE = '13'
        $env:MEMBER_TOKEN_NAMESPACE = 'imhear:passkeys:e2e:tokens'
        $env:MEMBER_PASSKEY_NAMESPACE = 'imhear:passkeys:e2e:journeys'
        $env:MEMBER_RATE_LIMIT_NAMESPACE = "imhear:passkeys:e2e:limits:$([Guid]::NewGuid().ToString('N'))"
        $env:MEMBER_PASSWORD_ENABLED = 'false'
        $env:MEMBER_PASSKEYS_ENABLED = 'true'
        $env:MEMBER_PASSKEY_RP_ID = 'localhost'
        $env:MEMBER_PASSKEY_ORIGIN = 'http://localhost:5173'
        $env:MEMBER_FRONTEND_URL = 'http://localhost:5173'
        $env:MEMBER_COOKIE_SECURE = 'false'
        $env:SERVER_PORT = '8081'
    }
    if ($Action -eq 'Start') {
        docker compose --env-file .env.auth.local -f compose.auth.yaml up -d --wait --wait-timeout 120
        if ($LASTEXITCODE -ne 0) { throw '회원 로컬 인프라 시작 실패' }
        Write-Host '회원 MySQL 13316, Redis 16389, Mailpit http://127.0.0.1:18035'
    } elseif ($Action -eq 'Test') {
        $env:MYSQL_PWD = $memberRootPassword
        try {
            "CREATE DATABASE IF NOT EXISTS imhear_member_test CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci; GRANT ALL ON imhear_member_test.* TO 'imhear_member'@'%';" |
                docker exec -i -e MYSQL_PWD imhear-auth-mysql-1 mysql -uroot
            if ($LASTEXITCODE -ne 0) { throw '회원 테스트 DB 준비 실패. Start 후 다시 실행하세요.' }
        } finally { Remove-Item Env:MYSQL_PWD -ErrorAction SilentlyContinue }
        # 로컬 발송 계정과 무관하게 자동 테스트 메일은 Mailpit에서만 수신한다.
        $env:MEMBER_MAIL_HOST = '127.0.0.1'
        $env:MEMBER_MAIL_PORT = '11035'
        $env:MEMBER_MAIL_USERNAME = ''
        $env:MEMBER_MAIL_PASSWORD = ''
        $env:MEMBER_MAIL_FROM = 'no-reply@imhear.local'
        $env:MEMBER_MAIL_STARTTLS = 'false'
        $env:MEMBER_INTEGRATION = 'true'
        Remove-Item Env:MEMBER_MYSQL_ROOT_PASSWORD -ErrorAction SilentlyContinue
        $env:MEMBER_ENABLED = 'false'
        & .\mvnw.cmd -B -ntp verify
        if ($LASTEXITCODE -ne 0) { throw '회원 테스트 실패' }
    } else {
        Remove-Item Env:MEMBER_MYSQL_ROOT_PASSWORD -ErrorAction SilentlyContinue
        $env:MEMBER_ENABLED = 'true'
        & .\mvnw.cmd spring-boot:run
        if ($LASTEXITCODE -ne 0) { throw '회원 서버 실행 실패' }
    }
} finally { Pop-Location }

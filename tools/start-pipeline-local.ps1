param([int]$Port = 8080)

$ErrorActionPreference = 'Stop'
$backendRoot = Split-Path $PSScriptRoot -Parent
if ([string]::IsNullOrWhiteSpace($env:JAVA_HOME)) {
    throw 'JAVA_HOME을 JDK 21 경로로 설정하세요.'
}
$javaExecutable = Join-Path $env:JAVA_HOME 'bin/java.exe'
if (-not (Test-Path -LiteralPath $javaExecutable)) {
    throw 'JAVA_HOME을 JDK 21 경로로 설정하세요.'
}
$localSettings = @{
    MARKET_PIPELINE_ENABLED = 'true'
    MARKET_REST_FALLBACK_ENABLED = 'true'
    MARKET_DATASET = 'live-paper'
    MARKET_ALLOW_REPLAY = 'false'
    MARKET_DB_URL = 'jdbc:mysql://127.0.0.1:13306/market_data?connectionTimeZone=UTC&forceConnectionTimeZoneToSession=true&connectTimeout=2000&socketTimeout=3000'
    MARKET_DB_USER = 'market_data'
    MARKET_DB_PASSWORD = 'local-development-only'
    MARKET_REDIS_HOST = '127.0.0.1'
    MARKET_REDIS_PORT = '16379'
}
$previousSettings = @{}
try {
    foreach ($setting in $localSettings.GetEnumerator()) {
        $previousSettings[$setting.Key] = [Environment]::GetEnvironmentVariable($setting.Key, 'Process')
        [Environment]::SetEnvironmentVariable($setting.Key, $setting.Value, 'Process')
    }
    & $javaExecutable -jar "$backendRoot/target/imhear-backend-0.0.1-SNAPSHOT.jar" "--server.port=$Port" '--server.address=127.0.0.1' '--spring.profiles.active=local'
} finally {
    foreach ($setting in $previousSettings.GetEnumerator()) {
        [Environment]::SetEnvironmentVariable($setting.Key, $setting.Value, 'Process')
    }
}

$ErrorActionPreference = "Stop"

$projectRoot = Split-Path -Parent $PSScriptRoot
$backendPath = Join-Path $projectRoot "backend"
$frontendPath = Join-Path $projectRoot "frontend"
$schemaPath = Join-Path $projectRoot "database\schema.sql"
$wingetCommand = Get-Command winget.exe -ErrorAction SilentlyContinue
$script:Status = [ordered]@{
    Java = "Pendiente"
    Node = "Pendiente"
    MySQL = "Pendiente"
    BackendEnv = "Pendiente"
    FrontendEnv = "Pendiente"
}

function Write-Info {
    param([string]$Message)
    Write-Host $Message -ForegroundColor Cyan
}

function Write-Ok {
    param([string]$Message)
    Write-Host $Message -ForegroundColor Green
}

function Write-Warn {
    param([string]$Message)
    Write-Host $Message -ForegroundColor Yellow
}

function Write-Fail {
    param([string]$Message)
    Write-Host $Message -ForegroundColor Red
}

function Read-DotEnv {
    param([Parameter(Mandatory = $true)][string]$Path)

    $values = @{}
    $lineNumber = 0
    foreach ($line in Get-Content -LiteralPath $Path) {
        $lineNumber++
        $trimmedLine = $line.Trim()
        if (-not $trimmedLine -or $trimmedLine.StartsWith("#")) {
            continue
        }

        if ($trimmedLine -notmatch '^([A-Za-z_][A-Za-z0-9_]*)\s*=(.*)$') {
            throw "Formato no valido en '$Path', linea $lineNumber."
        }

        $name = $Matches[1]
        $value = $Matches[2].Trim()
        if ($value.Length -ge 2 -and
            (($value.StartsWith('"') -and $value.EndsWith('"')) -or
             ($value.StartsWith("'") -and $value.EndsWith("'")))) {
            $value = $value.Substring(1, $value.Length - 2)
        }
        $values[$name] = $value
    }

    return $values
}

function Import-DotEnv {
    param([Parameter(Mandatory = $true)][string]$Path)

    $values = Read-DotEnv -Path $Path
    foreach ($entry in $values.GetEnumerator()) {
        if ($null -eq [Environment]::GetEnvironmentVariable($entry.Key, "Process")) {
            [Environment]::SetEnvironmentVariable($entry.Key, [string]$entry.Value, "Process")
        }
    }
}

function Ensure-EnvironmentFile {
    param(
        [Parameter(Mandatory = $true)][string]$TargetPath,
        [Parameter(Mandatory = $true)][string]$ExamplePath,
        [Parameter(Mandatory = $true)][string]$Label
    )

    if (Test-Path -LiteralPath $TargetPath) {
        return $true
    }

    if (-not (Test-Path -LiteralPath $ExamplePath)) {
        Write-Warn "${Label}: no existe '$TargetPath' ni su plantilla '$ExamplePath'."
        return $false
    }

    Copy-Item -LiteralPath $ExamplePath -Destination $TargetPath
    Write-Warn "Se creo '$TargetPath' desde la plantilla. Rellena las credenciales reales de MySQL/Firebase; guarda el JSON de Firebase fuera del repositorio."
    return $true
}

function Refresh-ProcessEnvironment {
    $machinePath = [Environment]::GetEnvironmentVariable("Path", "Machine")
    $userPath = [Environment]::GetEnvironmentVariable("Path", "User")
    $parts = @()
    foreach ($pathValue in @($machinePath, $userPath, $env:Path)) {
        if (-not $pathValue) { continue }
        foreach ($part in $pathValue -split ";") {
            $trimmedPart = $part.Trim()
            if ($trimmedPart -and -not ($parts | Where-Object { $_ -ieq $trimmedPart })) {
                $parts += $trimmedPart
            }
        }
    }
    if ($parts.Count -gt 0) {
        $env:Path = $parts -join ";"
    }

    $javaHome = [Environment]::GetEnvironmentVariable("JAVA_HOME", "Machine")
    if (-not $javaHome) {
        $javaHome = [Environment]::GetEnvironmentVariable("JAVA_HOME", "User")
    }
    if ($javaHome) {
        $env:JAVA_HOME = $javaHome
    }
}

function Get-NativeOutput {
    param(
        [Parameter(Mandatory = $true)][string]$Executable,
        [Parameter(Mandatory = $true)][string[]]$Arguments
    )

    $previousErrorActionPreference = $ErrorActionPreference
    $ErrorActionPreference = "Continue"
    try {
        return (& $Executable @Arguments 2>&1 | Out-String)
    }
    finally {
        $ErrorActionPreference = $previousErrorActionPreference
    }
}

function Find-Jdk21 {
    $candidates = New-Object "System.Collections.Generic.List[string]"
    $addCandidate = {
        param([string]$Candidate)
        if (-not $Candidate) { return }
        $path = $Candidate.Trim().Trim('"')
        if ((Split-Path -Leaf $path) -ieq "bin") {
            $path = Split-Path -Parent $path
        }
        if (Test-Path -LiteralPath $path) {
            if (-not $candidates.Contains($path)) {
                $candidates.Add($path)
            }
        }
    }

    if ($env:JAVA_HOME) { & $addCandidate $env:JAVA_HOME }

    $javaCommand = Get-Command java.exe -ErrorAction SilentlyContinue
    if ($javaCommand) {
        & $addCandidate (Split-Path -Parent (Split-Path -Parent $javaCommand.Source))
        try {
            $javaSettings = Get-NativeOutput -Executable $javaCommand.Source -Arguments @("-XshowSettings:properties", "-version")
            if ($javaSettings -match '(?m)^\s*java\.home\s*=\s*(.+?)\s*$') {
                & $addCandidate $Matches[1].Trim()
            }
        }
        catch {
            # Candidate checks below report whether this Java installation is usable.
        }
    }

    $javacCommand = Get-Command javac.exe -ErrorAction SilentlyContinue
    if ($javacCommand) {
        & $addCandidate (Split-Path -Parent (Split-Path -Parent $javacCommand.Source))
    }

    $searchRoots = @(
        (Join-Path $env:ProgramFiles "Java"),
        (Join-Path $env:ProgramFiles "Eclipse Adoptium"),
        (Join-Path $env:ProgramFiles "Eclipse Foundation"),
        (Join-Path $env:USERPROFILE ".jdks"),
        (Join-Path $env:LOCALAPPDATA "Programs\Eclipse Adoptium")
    )
    if (${env:ProgramFiles(x86)}) {
        $searchRoots += (Join-Path ${env:ProgramFiles(x86)} "Java")
    }

    foreach ($root in $searchRoots) {
        if (Test-Path -LiteralPath $root) {
            foreach ($folder in Get-ChildItem -LiteralPath $root -Directory -ErrorAction SilentlyContinue) {
                & $addCandidate $folder.FullName
            }
        }
    }

    foreach ($candidate in $candidates) {
        $javaPath = Join-Path $candidate "bin\java.exe"
        $javacPath = Join-Path $candidate "bin\javac.exe"
        if (-not (Test-Path -LiteralPath $javaPath) -or -not (Test-Path -LiteralPath $javacPath)) {
            continue
        }

        try {
            $javaVersion = Get-NativeOutput -Executable $javaPath -Arguments @("-version")
            $javacVersion = Get-NativeOutput -Executable $javacPath -Arguments @("-version")
            if ($javaVersion -match 'version "21(?:\.|")' -and $javacVersion -match 'javac 21(?:\.|$)') {
                return [pscustomobject]@{
                    Home = $candidate
                    JavaPath = $javaPath
                    JavacPath = $javacPath
                    JavaVersion = ($javaVersion -split "`r?`n" | Select-Object -First 1).Trim()
                    JavacVersion = $javacVersion.Trim()
                }
            }
        }
        catch {
            continue
        }
    }

    return $null
}

function Ensure-Jdk21 {
    $jdk = Find-Jdk21
    if (-not $jdk) {
        if (-not $script:WingetAvailable) {
            throw "No se encontro JDK 21 y winget no esta disponible para instalarlo."
        }

        Write-Warn "No se encontro JDK 21. Instalando Eclipse Temurin 21 con winget..."
        & $script:WingetPath install -e --id EclipseAdoptium.Temurin.21.JDK --accept-package-agreements --accept-source-agreements --silent --disable-interactivity
        $wingetExitCode = $LASTEXITCODE
        Refresh-ProcessEnvironment
        $jdk = Find-Jdk21
        if (-not $jdk) {
            if ($wingetExitCode -ne 0) {
                throw "winget devolvio el codigo $wingetExitCode y no se encontro un JDK 21 utilizable. Comprueba JAVA_HOME y las instalaciones bajo .jdks."
            }
            throw "winget termino, pero no se pudo localizar un JDK 21 utilizable."
        }
    }

    if (-not $jdk) {
        throw "La instalacion termino, pero no se pudo verificar Java y javac 21."
    }

    $env:JAVA_HOME = $jdk.Home
    $env:Path = "$($jdk.Home)\bin;$env:Path"
    $verifiedJava = Get-NativeOutput -Executable (Join-Path $env:JAVA_HOME "bin\java.exe") -Arguments @("-version")
    $verifiedJavac = Get-NativeOutput -Executable (Join-Path $env:JAVA_HOME "bin\javac.exe") -Arguments @("-version")
    if ($verifiedJava -notmatch 'version "21(?:\.|")' -or $verifiedJavac -notmatch 'javac 21(?:\.|$)') {
        throw "Java 21 o javac 21 no supero la verificacion final."
    }

    $script:Status.Java = "Java 21 y javac 21 verificados"
    Write-Ok "Java 21 listo: $env:JAVA_HOME"
}

function Find-NodeTools {
    $node = Get-Command node.exe -ErrorAction SilentlyContinue
    $npm = Get-Command npm.cmd -ErrorAction SilentlyContinue

    if (-not $node) {
        $knownNodePaths = @(
            (Join-Path $env:ProgramFiles "nodejs\node.exe"),
            (Join-Path $env:LOCALAPPDATA "Programs\nodejs\node.exe")
        )
        if (${env:ProgramFiles(x86)}) {
            $knownNodePaths += (Join-Path ${env:ProgramFiles(x86)} "nodejs\node.exe")
        }
        $nodePath = $knownNodePaths | Where-Object { Test-Path -LiteralPath $_ } | Select-Object -First 1
        if ($nodePath) { $node = [pscustomobject]@{ Source = $nodePath } }
    }

    if (-not $npm -and $node) {
        $siblingNpm = Join-Path (Split-Path -Parent $node.Source) "npm.cmd"
        if (Test-Path -LiteralPath $siblingNpm) {
            $npm = [pscustomobject]@{ Source = $siblingNpm }
        }
    }

    if ($node -and $npm) {
        try {
            $nodeVersion = & $node.Source --version 2>&1 | Out-String
            $npmVersion = & $npm.Source --version 2>&1 | Out-String
            if ($LASTEXITCODE -eq 0 -and $nodeVersion.Trim() -and $npmVersion.Trim()) {
                return [pscustomobject]@{
                    NodePath = $node.Source
                    NpmPath = $npm.Source
                    NodeVersion = $nodeVersion.Trim()
                    NpmVersion = $npmVersion.Trim()
                }
            }
        }
        catch {
            return $null
        }
    }

    return $null
}

function Ensure-NodeLts {
    $nodeTools = Find-NodeTools
    if (-not $nodeTools) {
        if (-not $script:WingetAvailable) {
            throw "Node.js LTS/npm no estan disponibles y winget no esta disponible para instalarlos."
        }

        Write-Warn "No se encontro Node.js/npm. Instalando Node.js LTS con winget..."
        & $script:WingetPath install -e --id OpenJS.NodeJS.LTS --accept-package-agreements --accept-source-agreements --silent --disable-interactivity
        if ($LASTEXITCODE -ne 0) {
            throw "winget no pudo instalar Node.js LTS (codigo $LASTEXITCODE)."
        }

        Refresh-ProcessEnvironment
        $nodeTools = Find-NodeTools
    }

    if (-not $nodeTools) {
        throw "La instalacion termino, pero node y npm no se pudieron verificar."
    }

    $script:NodeTools = $nodeTools
    $script:Status.Node = "Node.js $($nodeTools.NodeVersion); npm $($nodeTools.NpmVersion)"
    Write-Ok "Node.js $($nodeTools.NodeVersion) y npm $($nodeTools.NpmVersion) listos."
}

function Get-MySqlServices {
    return @(Get-Service -ErrorAction SilentlyContinue | Where-Object {
        $_.Name -match '(?i)mysql|maria' -or $_.DisplayName -match '(?i)mysql|maria'
    } | Sort-Object @{
        Expression = {
            if ($_.Name -match '(?i)mysql') { 0 } else { 1 }
        }
    }, Name)
}

function Find-MySqlClient {
    $mysqlCommand = Get-Command mysql.exe -ErrorAction SilentlyContinue
    if ($mysqlCommand) {
        return $mysqlCommand.Source
    }

    foreach ($service in Get-MySqlServices) {
        $serviceFilter = "Name='" + $service.Name.Replace("'", "''") + "'"
        $serviceDetails = Get-CimInstance -ClassName Win32_Service -Filter $serviceFilter -ErrorAction SilentlyContinue
        if ($serviceDetails.PathName -match '(?i)^"?(.+?mysqld\.exe)"?(?:\s|$)') {
            $serverPath = $Matches[1]
            $candidate = Join-Path (Split-Path -Parent $serverPath) "mysql.exe"
            if (Test-Path -LiteralPath $candidate) {
                return $candidate
            }
        }
    }

    $roots = @(
        (Join-Path $env:ProgramFiles "MySQL"),
        (Join-Path $env:ProgramFiles "MariaDB")
    )
    if (${env:ProgramFiles(x86)}) {
        $roots += (Join-Path ${env:ProgramFiles(x86)} "MySQL")
        $roots += (Join-Path ${env:ProgramFiles(x86)} "MariaDB")
    }

    foreach ($root in $roots) {
        if (Test-Path -LiteralPath $root) {
            $client = Get-ChildItem -LiteralPath $root -Filter mysql.exe -File -Recurse -ErrorAction SilentlyContinue |
                Select-Object -First 1
            if ($client) {
                return $client.FullName
            }
        }
    }

    return $null
}

function Test-TcpPort {
    param(
        [Parameter(Mandatory = $true)][string]$HostName,
        [Parameter(Mandatory = $true)][int]$Port,
        [int]$TimeoutMilliseconds = 1500
    )

    $client = New-Object System.Net.Sockets.TcpClient
    try {
        $connect = $client.BeginConnect($HostName, $Port, $null, $null)
        if (-not $connect.AsyncWaitHandle.WaitOne($TimeoutMilliseconds, $false)) {
            return $false
        }
        $client.EndConnect($connect)
        return $client.Connected
    }
    catch {
        return $false
    }
    finally {
        $client.Close()
    }
}

function Wait-TcpPort {
    param(
        [string]$HostName,
        [int]$Port,
        [int]$TimeoutSeconds = 60
    )

    $deadline = (Get-Date).AddSeconds($TimeoutSeconds)
    while ((Get-Date) -lt $deadline) {
        if (Test-TcpPort -HostName $HostName -Port $Port) {
            return $true
        }
        Start-Sleep -Seconds 2
    }
    return $false
}

function Get-DatabaseConnection {
    $url = $env:SPRING_DATASOURCE_URL
    if (-not $url) {
        $url = "jdbc:mysql://localhost:3306/hAIr"
    }

    if ($url -notmatch '^jdbc:mysql://(?<authority>[^/?]+)(?:/(?<database>[^?]*))?') {
        throw "SPRING_DATASOURCE_URL no tiene una URL JDBC MySQL reconocible."
    }

    $authority = $Matches.authority
    $database = $Matches.database
    if ($authority -match '^\[(?<host>[^\]]+)\](?::(?<port>\d+))?$') {
        $hostName = $Matches.host
        $port = if ($Matches.port) { [int]$Matches.port } else { 3306 }
    }
    elseif ($authority -match '^(?<host>[^:]+)(?::(?<port>\d+))?$') {
        $hostName = $Matches.host
        $port = if ($Matches.port) { [int]$Matches.port } else { 3306 }
    }
    else {
        throw "No se pudo interpretar el host/puerto de SPRING_DATASOURCE_URL."
    }

    if (-not $database) {
        $database = "hAIr"
    }

    if ($database -ne "hAIr") {
        throw "La URL JDBC apunta a '$database', pero database/schema.sql inicializa la base 'hAIr'."
    }

    return [pscustomobject]@{
        Host = $hostName
        Port = $port
        Database = $database
    }
}

function Ensure-MySqlServer {
    param([pscustomobject]$Connection)

    $localHosts = @("localhost", "127.0.0.1", "::1")
    if (Test-TcpPort -HostName $Connection.Host -Port $Connection.Port) {
        $script:Status.MySQL = "Puerto $($Connection.Port) disponible"
        Write-Ok "MySQL responde en $($Connection.Host):$($Connection.Port)."
        return
    }

    if ($localHosts -notcontains $Connection.Host) {
        throw "No hay conexion al MySQL remoto $($Connection.Host):$($Connection.Port); no se intentara instalar un servidor local."
    }

    $services = Get-MySqlServices
    if ($services.Count -eq 0) {
        if (-not $script:WingetAvailable) {
            throw "MySQL no esta instalado y winget no esta disponible. Instala MySQL Server y configura su contrasena root."
        }

        Write-Warn "No se encontro un servicio MySQL/MariaDB. Intentando instalar Oracle MySQL Server..."
        & $script:WingetPath install -e --id Oracle.MySQL --accept-package-agreements --accept-source-agreements --silent --disable-interactivity
        if ($LASTEXITCODE -ne 0) {
            throw "winget no pudo instalar Oracle MySQL (codigo $LASTEXITCODE). Instala MySQL Server manualmente y configura la contrasena root."
        }

        Refresh-ProcessEnvironment
        $services = Get-MySqlServices
        if ($services.Count -eq 0) {
            throw "MySQL se instalo, pero no se encontro su servicio. Completa la configuracion inicial de MySQL/root y vuelve a ejecutar."
        }
    }

    foreach ($service in $services) {
        if ($service.Status -eq "Running") {
            continue
        }

        try {
            Write-Warn "Iniciando servicio $($service.Name)..."
            Start-Service -Name $service.Name -ErrorAction Stop
        }
        catch {
            Write-Warn "No se pudo iniciar $($service.Name). Puede ser necesario ejecutar el lanzador como Administrador."
        }

        if (Wait-TcpPort -HostName $Connection.Host -Port $Connection.Port -TimeoutSeconds 60) {
            $script:Status.MySQL = "Servicio $($service.Name) activo; puerto $($Connection.Port) disponible"
            Write-Ok "MySQL responde en $($Connection.Host):$($Connection.Port)."
            return
        }
    }

    if (Wait-TcpPort -HostName $Connection.Host -Port $Connection.Port -TimeoutSeconds 10) {
        $script:Status.MySQL = "Puerto $($Connection.Port) disponible"
        Write-Ok "MySQL responde en $($Connection.Host):$($Connection.Port)."
        return
    }

    throw "MySQL no responde en el puerto $($Connection.Port). Comprueba el servicio y, si acaba de instalarse, completa la configuracion inicial y la contrasena root."
}

function New-MySqlOptionsFile {
    param(
        [string]$Username,
        [string]$Password,
        [string]$HostName,
        [int]$Port
    )

    $path = Join-Path $env:TEMP ("hair-mysql-" + [Guid]::NewGuid().ToString("N") + ".cnf")
    $quotedPassword = '"' + ($Password.Replace('\', '\\').Replace('"', '\"')) + '"'
    $content = "[client]`r`nuser=$Username`r`npassword=$quotedPassword`r`nhost=$HostName`r`nport=$Port`r`n"
    $encoding = New-Object System.Text.UTF8Encoding($false)
    [System.IO.File]::WriteAllText($path, $content, $encoding)

    $identity = [Security.Principal.WindowsIdentity]::GetCurrent()
    $acl = Get-Acl -LiteralPath $path
    $acl.SetAccessRuleProtection($true, $false)
    $acl.SetOwner($identity.User)
    $rule = New-Object System.Security.AccessControl.FileSystemAccessRule(
        $identity.User,
        [System.Security.AccessControl.FileSystemRights]::FullControl,
        [System.Security.AccessControl.AccessControlType]::Allow
    )
    $acl.AddAccessRule($rule)
    Set-Acl -LiteralPath $path -AclObject $acl
    return $path
}

function Invoke-MySqlQuery {
    param(
        [string]$ClientPath,
        [string]$OptionsPath,
        [string]$Query
    )

    $output = & $ClientPath "--defaults-extra-file=$OptionsPath" --batch --skip-column-names -e $Query 2>&1
    $exitCode = $LASTEXITCODE
    if ($exitCode -ne 0) {
        throw "El cliente MySQL no pudo ejecutar la consulta. Comprueba usuario/contrasena, host y permisos. Detalle: $($output -join ' ')"
    }
    return ($output -join "").Trim()
}

function Initialize-DatabaseIfNeeded {
    param([pscustomobject]$Connection)

    $clientPath = Find-MySqlClient
    if (-not $clientPath) {
        $script:Status.MySQL = "Servidor disponible; cliente mysql.exe no localizado"
        Write-Warn "El servidor responde, pero no se encontro mysql.exe; se omitio la comprobacion/importacion automatica del esquema."
        return
    }

    $username = $env:SPRING_DATASOURCE_USERNAME
    if (-not $username) { $username = "root" }
    $password = $env:SPRING_DATASOURCE_PASSWORD
    if ([string]::IsNullOrWhiteSpace($password)) {
        $script:Status.MySQL = "Puerto disponible; esquema sin verificar (falta contrasena)"
        Write-Warn "SPRING_DATASOURCE_PASSWORD esta vacia; no se consultara MySQL ni se importara database/schema.sql."
        return
    }

    if (-not (Test-Path -LiteralPath $schemaPath)) {
        throw "No se encuentra el esquema de base de datos: $schemaPath"
    }

    $optionsPath = $null
    $schemaOutputPath = Join-Path $env:TEMP ("hair-schema-" + [Guid]::NewGuid().ToString("N") + ".out")
    $schemaErrorPath = Join-Path $env:TEMP ("hair-schema-" + [Guid]::NewGuid().ToString("N") + ".err")
    try {
        $optionsPath = New-MySqlOptionsFile -Username $username -Password $password -HostName $Connection.Host -Port $Connection.Port
        $exists = Invoke-MySqlQuery -ClientPath $clientPath -OptionsPath $optionsPath -Query "SELECT COUNT(*) FROM information_schema.schemata WHERE schema_name='hAIr';"
        if ($exists -eq "1") {
            $script:Status.MySQL = "Servidor y base hAIr verificados"
            Write-Ok "La base de datos hAIr ya existe; no se ejecutara el esquema otra vez."
            return
        }

        Write-Warn "No existe la base hAIr. Creando la base de datos desde database/schema.sql..."
        $arguments = '--defaults-extra-file="{0}" --batch' -f $optionsPath
        $process = Start-Process -FilePath $clientPath -ArgumentList $arguments `
            -RedirectStandardInput $schemaPath `
            -RedirectStandardOutput $schemaOutputPath `
            -RedirectStandardError $schemaErrorPath `
            -NoNewWindow -PassThru -Wait
        if ($process.ExitCode -ne 0) {
            $detail = ""
            if (Test-Path -LiteralPath $schemaErrorPath) {
                $detail = (Get-Content -LiteralPath $schemaErrorPath -Raw).Trim()
            }
            throw "No se pudo ejecutar database/schema.sql con mysql.exe. Comprueba los permisos del usuario. $detail"
        }

        $exists = Invoke-MySqlQuery -ClientPath $clientPath -OptionsPath $optionsPath -Query "SELECT COUNT(*) FROM information_schema.schemata WHERE schema_name='hAIr';"
        if ($exists -ne "1") {
            throw "El esquema se ejecuto, pero la base de datos hAIr no aparece en MySQL."
        }
        $script:Status.MySQL = "Servidor y base hAIr creados/verificados"
        Write-Ok "La base de datos hAIr se creo correctamente."
    }
    finally {
        foreach ($temporaryPath in @($optionsPath, $schemaOutputPath, $schemaErrorPath)) {
            if ($temporaryPath -and (Test-Path -LiteralPath $temporaryPath)) {
                Remove-Item -LiteralPath $temporaryPath -Force -ErrorAction SilentlyContinue
            }
        }
    }
}

function Ensure-FrontendDependencies {
    $nodeModulesPath = Join-Path $frontendPath "node_modules"
    $packagePath = Join-Path $frontendPath "package.json"
    $lockPath = Join-Path $frontendPath "package-lock.json"
    $installedLockPath = Join-Path $nodeModulesPath ".package-lock.json"
    $needsInstall = -not (Test-Path -LiteralPath $nodeModulesPath)

    if (-not $needsInstall) {
        $installedMarker = if (Test-Path -LiteralPath $installedLockPath) {
            Get-Item -LiteralPath $installedLockPath
        }
        else {
            Get-Item -LiteralPath $nodeModulesPath
        }
        $sourceFiles = @($packagePath)
        if (Test-Path -LiteralPath $lockPath) { $sourceFiles += $lockPath }
        foreach ($sourcePath in $sourceFiles) {
            if ((Get-Item -LiteralPath $sourcePath).LastWriteTimeUtc -gt $installedMarker.LastWriteTimeUtc) {
                $needsInstall = $true
                break
            }
        }
    }

    if (-not $needsInstall) {
        Write-Ok "Las dependencias del frontend estan al dia."
        return
    }

    Write-Warn "Instalando/actualizando dependencias del frontend con npm install..."
    Push-Location $frontendPath
    try {
        & $script:NodeTools.NpmPath install
        if ($LASTEXITCODE -ne 0) {
            throw "npm install fallo (codigo $LASTEXITCODE)."
        }
    }
    finally {
        Pop-Location
    }
}

function Prepare-Backend {
    $mavenWrapper = Join-Path $backendPath "mvnw.cmd"
    if (-not (Test-Path -LiteralPath $mavenWrapper)) {
        throw "No se encuentra backend\mvnw.cmd."
    }

    Write-Info "Preparando Maven y descargando dependencias del backend..."
    Push-Location $backendPath
    try {
        & $mavenWrapper -DskipTests compile
        if ($LASTEXITCODE -ne 0) {
            throw "Maven no pudo compilar el backend (codigo $LASTEXITCODE)."
        }
    }
    finally {
        Pop-Location
    }
}

function Test-HttpEndpoint {
    param([string]$Url)

    try {
        $response = Invoke-WebRequest -Uri $Url -Method Get -TimeoutSec 3 -UseBasicParsing
        return ($response.StatusCode -ge 200 -and $response.StatusCode -lt 400)
    }
    catch {
        return $false
    }
}

function Wait-HttpEndpoint {
    param(
        [string]$Url,
        [int]$TimeoutSeconds
    )

    $deadline = (Get-Date).AddSeconds($TimeoutSeconds)
    while ((Get-Date) -lt $deadline) {
        if (Test-HttpEndpoint -Url $Url) {
            return $true
        }
        Start-Sleep -Seconds 2
    }
    return $false
}

function Start-CommandWindow {
    param(
        [string]$Title,
        [string]$BatchPath,
        [string]$BatchArgument
    )

    $command = "title $Title & call `"$BatchPath`""
    if ($BatchArgument) {
        $command += " $BatchArgument"
    }
    return Start-Process -FilePath $env:ComSpec -ArgumentList @("/k", $command) -WorkingDirectory $projectRoot -PassThru
}

try {
    Write-Info "=========================================="
    Write-Info "      INICIO AUTOMATICO DE hAIr"
    Write-Info "=========================================="

    if (-not (Test-Path -LiteralPath $backendPath) -or -not (Test-Path -LiteralPath $frontendPath)) {
        throw "No se encontraron las carpetas backend y frontend dentro del proyecto."
    }

    $script:WingetAvailable = [bool]$wingetCommand
    $script:WingetPath = if ($wingetCommand) { $wingetCommand.Source } else { $null }
    if (-not $script:WingetAvailable) {
        Write-Warn "winget no esta disponible. Actualiza 'Instalador de aplicacion' (App Installer) desde Microsoft Store."
        Write-Warn "Las herramientas ya instaladas se pueden usar; no sera posible instalar automaticamente las que falten."
    }

    $backendEnvPath = Join-Path $backendPath ".env"
    $rootEnvPath = Join-Path $projectRoot ".env"
    $backendExamplePath = Join-Path $backendPath ".env.example"
    if (-not (Test-Path -LiteralPath $backendEnvPath) -and -not (Test-Path -LiteralPath $rootEnvPath)) {
        Ensure-EnvironmentFile -TargetPath $backendEnvPath -ExamplePath $backendExamplePath -Label "Backend" | Out-Null
    }
    $effectiveBackendEnv = if (Test-Path -LiteralPath $backendEnvPath) {
        $backendEnvPath
    }
    elseif (Test-Path -LiteralPath $rootEnvPath) {
        $rootEnvPath
    }
    else {
        $null
    }

    if ($effectiveBackendEnv) {
        Import-DotEnv -Path $effectiveBackendEnv
        $script:Status.BackendEnv = "Disponible ($([IO.Path]::GetFileName($effectiveBackendEnv)))"
        if ([string]::IsNullOrWhiteSpace($env:FIREBASE_PROJECT_ID)) {
            Write-Warn "FIREBASE_PROJECT_ID no esta configurado en el backend."
        }
        if ([string]::IsNullOrWhiteSpace($env:GOOGLE_APPLICATION_CREDENTIALS)) {
            Write-Warn "GOOGLE_APPLICATION_CREDENTIALS no esta configurado; el backend no podra verificar tokens Firebase."
        }
        else {
            $credentialPath = $env:GOOGLE_APPLICATION_CREDENTIALS
            if (-not [IO.Path]::IsPathRooted($credentialPath)) {
                $credentialPath = Join-Path $backendPath $credentialPath
            }
            if (-not (Test-Path -LiteralPath $credentialPath -PathType Leaf)) {
                Write-Warn "No se encuentra el JSON indicado por GOOGLE_APPLICATION_CREDENTIALS."
            }
            else {
                $rootPrefix = [IO.Path]::GetFullPath($projectRoot).TrimEnd('\') + '\'
                $fullCredentialPath = [IO.Path]::GetFullPath($credentialPath)
                if ($fullCredentialPath.StartsWith($rootPrefix, [StringComparison]::OrdinalIgnoreCase)) {
                    Write-Warn "El JSON de Firebase Admin esta dentro del repositorio; muevelo fuera del proyecto."
                }
            }
        }
    }
    else {
        $script:Status.BackendEnv = "Falta; se usaran variables del proceso/valores por defecto"
        Write-Warn "No se encontro backend\.env ni .env en la raiz. Completa la configuracion Firebase y MySQL antes de usar la aplicacion."
    }

    $frontendEnvPath = Join-Path $frontendPath ".env.local"
    $frontendDotEnvPath = Join-Path $frontendPath ".env"
    $frontendExamplePath = Join-Path $frontendPath ".env.example"
    if (-not (Test-Path -LiteralPath $frontendEnvPath) -and -not (Test-Path -LiteralPath $frontendDotEnvPath)) {
        Ensure-EnvironmentFile -TargetPath $frontendEnvPath -ExamplePath $frontendExamplePath -Label "Frontend" | Out-Null
    }

    $frontendConfigPath = if (Test-Path -LiteralPath $frontendEnvPath) {
        $frontendEnvPath
    }
    elseif (Test-Path -LiteralPath $frontendDotEnvPath) {
        $frontendDotEnvPath
    }
    else {
        $null
    }
    if (-not $frontendConfigPath) {
        $script:Status.FrontendEnv = "Falta"
        Write-Warn "No existe frontend\.env.local ni frontend\.env; rellena Firebase Web y VITE_API_URL."
    }
    else {
        $frontendValues = Read-DotEnv -Path $frontendConfigPath
        $requiredFirebaseKeys = @(
            "VITE_FIREBASE_API_KEY",
            "VITE_FIREBASE_AUTH_DOMAIN",
            "VITE_FIREBASE_PROJECT_ID",
            "VITE_FIREBASE_STORAGE_BUCKET",
            "VITE_FIREBASE_MESSAGING_SENDER_ID",
            "VITE_FIREBASE_APP_ID"
        )
        $missingFirebaseKeys = @($requiredFirebaseKeys | Where-Object {
            -not $frontendValues.ContainsKey($_) -or [string]::IsNullOrWhiteSpace([string]$frontendValues[$_])
        })
        if ($missingFirebaseKeys.Count -gt 0) {
            $script:Status.FrontendEnv = "Existe, faltan credenciales Firebase Web"
            Write-Warn "La configuracion frontend existe, pero faltan valores Firebase Web: $($missingFirebaseKeys -join ', ')."
        }
        else {
            $script:Status.FrontendEnv = "Disponible y Firebase Web configurado"
        }
    }

    Ensure-Jdk21
    Ensure-NodeLts

    $dbConnection = Get-DatabaseConnection
    Ensure-MySqlServer -Connection $dbConnection
    Initialize-DatabaseIfNeeded -Connection $dbConnection

    Ensure-FrontendDependencies
    Prepare-Backend

    $backendUrl = "http://localhost:8080/api/prueba"
    $backendPortBusy = Test-TcpPort -HostName "localhost" -Port 8080
    if ($backendPortBusy) {
        if (-not (Test-HttpEndpoint -Url $backendUrl)) {
            throw "El puerto 8080 esta ocupado, pero $backendUrl no responde correctamente. Cierra la otra aplicacion y vuelve a intentar."
        }
        Write-Ok "Backend ya disponible en http://localhost:8080; no se abrira otra instancia."
    }
    else {
        $backendLauncher = Join-Path $projectRoot "iniciar-backend.bat"
        if (-not (Test-Path -LiteralPath $backendLauncher)) {
            $backendLauncher = Join-Path $projectRoot "iniciar-backed.bat"
        }
        if (-not (Test-Path -LiteralPath $backendLauncher)) {
            throw "No se encontro iniciar-backend.bat ni el lanzador existente iniciar-backed.bat."
        }

        Write-Info "Abriendo backend en una terminal independiente..."
        Start-CommandWindow -Title "hAIr - Backend" -BatchPath $backendLauncher -BatchArgument "" | Out-Null
        if (-not (Wait-HttpEndpoint -Url $backendUrl -TimeoutSeconds 300)) {
            throw "El backend no respondio en $backendUrl en 5 minutos. Revisa la ventana 'hAIr - Backend'."
        }
        Write-Ok "Backend iniciado y respondiendo en http://localhost:8080."
    }

    $frontendUrl = "http://localhost:5173/"
    $frontendPortBusy = Test-TcpPort -HostName "localhost" -Port 5173
    if ($frontendPortBusy) {
        if (-not (Test-HttpEndpoint -Url $frontendUrl)) {
            throw "El puerto 5173 esta ocupado, pero Vite no responde. Libera el puerto y vuelve a iniciar."
        }
        Write-Ok "Frontend ya disponible en http://localhost:5173; no se abrira otra instancia."
    }
    else {
        $frontendLauncher = Join-Path $projectRoot "iniciar-frontend.bat"
        if (-not (Test-Path -LiteralPath $frontendLauncher)) {
            throw "No se encontro iniciar-frontend.bat."
        }

        Write-Info "Backend listo; abriendo frontend en una terminal independiente..."
        Start-CommandWindow -Title "hAIr - Frontend" -BatchPath $frontendLauncher -BatchArgument "--strict-port" | Out-Null
        if (-not (Wait-HttpEndpoint -Url $frontendUrl -TimeoutSeconds 120)) {
            throw "Vite no respondio en $frontendUrl en 2 minutos. Revisa la ventana 'hAIr - Frontend'."
        }
        Write-Ok "Frontend iniciado y respondiendo en http://localhost:5173."
    }

    Write-Host ""
    Write-Ok "hAIr esta listo."
    Write-Host ("Java:       {0}" -f $script:Status.Java)
    Write-Host ("Node/npm:   {0}" -f $script:Status.Node)
    Write-Host ("MySQL:      {0}" -f $script:Status.MySQL)
    Write-Host ("Backend env: {0}" -f $script:Status.BackendEnv)
    Write-Host ("Frontend env: {0}" -f $script:Status.FrontendEnv)
    Write-Host "Frontend:   http://localhost:5173" -ForegroundColor Green
    Write-Host "Backend:    http://localhost:8080" -ForegroundColor Green
}
catch {
    Write-Fail ""
    Write-Fail "ERROR: $($_.Exception.Message)"
    exit 1
}

#requires -Version 7.2
<#
.SYNOPSIS
  Prepara tres viajes en ruta y mueve los camiones por carretera para la demostración del mapa (US46 y US47).

.DESCRIPTION
  Usa la empresa demo de seed-demo.ps1, que debe haberse ejecutado antes. Agrega un tercer conductor y la
  unidad RIN-104 y deja en ruta Lima a Trujillo, Lima a Arequipa y Lima a Chiclayo. Después envía cada
  pocos segundos la ubicación de cada camión con la cuenta de su conductor, como lo hace la aplicación
  móvil. Se detiene con Ctrl+C.

.EXAMPLE
  pwsh -File scripts/demo-map.ps1 -GatewayUrl http://localhost:8000
.EXAMPLE
  pwsh -File scripts/demo-map.ps1 -GatewayUrl https://<gateway> -SetupOnly
#>
[CmdletBinding()]
param(
  [string]$GatewayUrl = '',
  [string]$EnvFile = '',
  [int]$IntervalSeconds = 10,
  [int]$DurationMinutes = 180,
  [switch]$SetupOnly
)

$ErrorActionPreference = 'Stop'
# Al cargar seed-demo.ps1 sus parámetros se reinician en este ámbito; se guardan antes.
$requestedGateway = $GatewayUrl
$requestedEnvFile = $EnvFile
. (Join-Path $PSScriptRoot 'seed-demo.ps1')
$GatewayUrl = $requestedGateway
$EnvFile = $requestedEnvFile

$config = Resolve-DemoConfiguration -GatewayUrlParam $GatewayUrl -EnvFileParam $EnvFile
$gw = $config.GatewayUrl
$envPath = if ($EnvFile) { $EnvFile } else { Join-Path (Resolve-Path (Join-Path $PSScriptRoot '..')).Path '.env.demo-company' }
$extra = Import-DemoEnvFile -Path $envPath
foreach ($key in 'DEMO_DRIVER3_NAME', 'DEMO_DRIVER3_EMAIL', 'DEMO_DRIVER3_PASSWORD') {
  if ([string]::IsNullOrWhiteSpace($extra[$key])) { throw "Falta $key en $envPath." }
}
$today = [DateTime]::UtcNow.Date

function Get-SessionToken {
  <# Inicia sesión y devuelve el token de acceso. #>
  param([string]$Email, [string]$Password)
  $res = Invoke-RindeApi -GatewayUrl $gw -Method 'POST' -Path '/api/v1/auth/sign-in' `
    -Body @{ email = $Email; password = $Password } -ExpectedStatus @(200)
  return [string]$res.Data.accessToken
}

function Ensure-DemoDriver3 {
  <# Crea y activa la cuenta del tercer conductor y su ficha en Fleet. #>
  param([string]$AdminToken, [string]$OpsToken)
  $email = $extra['DEMO_DRIVER3_EMAIL'].ToLowerInvariant()
  $users = @((Invoke-RindeApi -GatewayUrl $gw -Method 'GET' -Path '/api/v1/users' -Token $AdminToken).Data)
  $user = $users | Where-Object { $_.email -and $_.email.ToLowerInvariant() -eq $email } | Select-Object -First 1
  if ($null -eq $user) {
    $user = (Invoke-RindeApi -GatewayUrl $gw -Method 'POST' -Path '/api/v1/users' -Token $AdminToken `
        -Body @{ fullName = $extra['DEMO_DRIVER3_NAME']; email = $email; role = 'DRIVER' } -ExpectedStatus @(201)).Data
  }
  if ($user.status -eq 'INVITED') {
    $platformToken = Get-PlatformOwnerToken -GatewayUrl $gw -Email $config.PlatformOwnerEmail -Password $config.PlatformOwnerPassword
    $mail = Wait-UntilCondition -TimeoutSeconds 30 `
      -TimeoutMessage "No se encontró la invitación de $email en el buzón de demostración." `
      -Probe { Get-DemoMailboxToken -GatewayUrl $gw -PlatformToken $platformToken -RecipientEmail $email -Purpose 'INVITATION' }
    $null = Invoke-RindeApi -GatewayUrl $gw -Method 'POST' -Path '/api/v1/auth/password' `
      -Body @{ token = $mail.Token; password = $extra['DEMO_DRIVER3_PASSWORD'] } -ExpectedStatus @(204)
  }
  $drivers = @((Invoke-RindeApi -GatewayUrl $gw -Method 'GET' -Path '/api/v1/drivers' -Token $OpsToken).Data)
  $driver = $drivers | Where-Object { [string]$_.userId -eq [string]$user.id -or $_.documentNumber -eq '44556673' } | Select-Object -First 1
  if ($null -eq $driver) {
    $driver = (Invoke-RindeApi -GatewayUrl $gw -Method 'POST' -Path '/api/v1/drivers' -Token $OpsToken `
        -Body @{
          userId                = [string]$user.id
          fullName              = $extra['DEMO_DRIVER3_NAME']
          documentType          = 'DNI'
          documentNumber        = '44556673'
          licenseNumber         = 'Q44556673'
          licenseCategory       = 'AIIIC'
          licenseExpirationDate = $today.AddDays(365).ToString('yyyy-MM-dd')
        } -ExpectedStatus @(201)).Data
  }
  return $driver
}

function Ensure-DemoVehicle104 {
  <# Registra la unidad RIN-104 con su mantenimiento al día. #>
  param([string]$OpsToken)
  $vehicles = @((Invoke-RindeApi -GatewayUrl $gw -Method 'GET' -Path '/api/v1/vehicles' -Token $OpsToken).Data)
  $vehicle = $vehicles | Where-Object { $_.plateNumber -eq 'RIN-104' } | Select-Object -First 1
  if ($null -eq $vehicle) {
    $vehicle = (Invoke-RindeApi -GatewayUrl $gw -Method 'POST' -Path '/api/v1/vehicles' -Token $OpsToken `
        -Body @{ plateNumber = 'RIN-104'; brand = 'Volvo'; model = 'FMX 500'; modelYear = 2024; payloadCapacityKg = 27000.00 } `
        -ExpectedStatus @(201)).Data
    $null = Invoke-RindeApi -GatewayUrl $gw -Method 'POST' -Path "/api/v1/vehicles/$($vehicle.id)/maintenances" -Token $OpsToken `
      -Body @{
        vehicleId           = $vehicle.id
        maintenanceType     = 'PREVENTIVE'
        executionDate       = $today.AddDays(-10).ToString('yyyy-MM-dd')
        mileage             = 18300
        cost                = 900.00
        nextMaintenanceDate = $today.AddDays(80).ToString('yyyy-MM-dd')
        notes               = 'Mantenimiento preventivo al dia'
      } -ExpectedStatus @(201)
  }
  return $vehicle
}

function Ensure-InRouteTrip {
  <# Deja un viaje en ruta con su unidad y conductor; reutiliza el que ya exista sin terminar. #>
  param($Spec, [string]$OpsToken, [string]$DriverToken)
  $trips = @((Invoke-RindeApi -GatewayUrl $gw -Method 'GET' -Path '/api/v1/trips' -Token $OpsToken).Data)
  # Solo se reutiliza un viaje de la misma ruta que sea de este conductor o que siga sin asignar.
  $trip = $trips | Where-Object {
    $_.origin -eq $Spec.Origin -and $_.destination -eq $Spec.Destination -and (
      ($_.status -in @('ASSIGNED', 'IN_ROUTE') -and [string]$_.driverId -eq [string]$Spec.DriverId) -or
      ($_.status -eq 'SCHEDULED' -and -not $_.driverId))
  } | Select-Object -First 1
  if ($null -eq $trip) {
    $trip = (Invoke-RindeApi -GatewayUrl $gw -Method 'POST' -Path '/api/v1/trips' -Token $OpsToken `
        -Body @{
          origin           = $Spec.Origin
          destination      = $Spec.Destination
          cargoDescription = $Spec.Cargo
          cargoWeightKg    = $Spec.WeightKg
          departureDate    = $Spec.DepartureDate
          confirmPastDate  = $false
        } -ExpectedStatus @(201)).Data
  }
  if ($Spec.InRoute -and $trip.status -eq 'SCHEDULED') {
    $null = Invoke-RindeApi -GatewayUrl $gw -Method 'PUT' -Path "/api/v1/trips/$($trip.id)/assignment" -Token $OpsToken `
      -Body @{ vehicleId = $Spec.VehicleId; driverId = $Spec.DriverId; confirmOverdueMaintenance = $false } -ExpectedStatus @(200)
    $trip = (Invoke-RindeApi -GatewayUrl $gw -Method 'GET' -Path "/api/v1/trips/$($trip.id)" -Token $OpsToken).Data
  }
  if ($Spec.InRoute -and $trip.status -eq 'ASSIGNED') {
    $trip = (Invoke-RindeApi -GatewayUrl $gw -Method 'POST' -Path "/api/v1/trips/$($trip.id)/start" -Token $DriverToken).Data
  }
  return $trip
}

function Read-RoadPath {
  <# Lee el recorrido por carretera y precalcula la distancia acumulada de cada punto. #>
  param([string]$Origin, [string]$Destination)
  $file = Join-Path $PSScriptRoot "demo-routes/$($Origin.ToLowerInvariant())-$($Destination.ToLowerInvariant()).json"
  $points = (Get-Content -LiteralPath $file -Raw | ConvertFrom-Json).coordinates
  $cumulative = [double[]]::new($points.Count)
  for ($i = 1; $i -lt $points.Count; $i++) {
    $dx = ($points[$i][0] - $points[$i - 1][0]) * [Math]::Cos($points[$i][1] * [Math]::PI / 180)
    $dy = $points[$i][1] - $points[$i - 1][1]
    $cumulative[$i] = $cumulative[$i - 1] + [Math]::Sqrt($dx * $dx + $dy * $dy)
  }
  return [pscustomobject]@{ Points = $points; Cumulative = $cumulative; Total = $cumulative[-1] }
}

function Get-PointAlong {
  <# Punto [longitud, latitud] a la fracción indicada del recorrido. #>
  param($Path, [double]$Fraction)
  $target = [Math]::Min([Math]::Max($Fraction, 0), 1) * $Path.Total
  for ($i = 1; $i -lt $Path.Points.Count; $i++) {
    if ($Path.Cumulative[$i] -ge $target) {
      $span = $Path.Cumulative[$i] - $Path.Cumulative[$i - 1]
      $t = if ($span -gt 0) { ($target - $Path.Cumulative[$i - 1]) / $span } else { 0 }
      $a = $Path.Points[$i - 1]; $b = $Path.Points[$i]
      return @(($a[0] + ($b[0] - $a[0]) * $t), ($a[1] + ($b[1] - $a[1]) * $t))
    }
  }
  return @($Path.Points[-1][0], $Path.Points[-1][1])
}

# Preparación de datos
$auth = Ensure-DemoTenantAndUsers -Config $config
$fleet = Ensure-DemoFleet -GatewayUrl $gw -Auth $auth -Config $config -Today $today
$driver3 = Ensure-DemoDriver3 -AdminToken $auth.AdminToken -OpsToken $auth.OpsToken
$vehicle104 = Ensure-DemoVehicle104 -OpsToken $auth.OpsToken
$driver3Token = Get-SessionToken -Email $extra['DEMO_DRIVER3_EMAIL'] -Password $extra['DEMO_DRIVER3_PASSWORD']
$todayText = $today.ToString('yyyy-MM-dd')

$specs = @(
  @{ Origin = 'Lima'; Destination = 'Trujillo'; Cargo = 'Abarrotes y productos envasados'; WeightKg = 18000; DepartureDate = $todayText
     InRoute = $true; VehicleId = $fleet.Vehicles['Ok'].id; DriverId = $fleet.Drivers['Driver1'].id; Email = $config.Driver1Email
     Password = $config.Driver1Password; Token = $auth.Driver1Token; Start = 0.30; End = 0.80 },
  @{ Origin = 'Lima'; Destination = 'Arequipa'; Cargo = 'Materiales de construccion'; WeightKg = 22000; DepartureDate = $todayText
     InRoute = $true; VehicleId = $fleet.Vehicles['DueSoon'].id; DriverId = $fleet.Drivers['Driver2'].id; Email = $config.Driver2Email
     Password = $config.Driver2Password; Token = $auth.Driver2Token; Start = 0.12; End = 0.45 },
  @{ Origin = 'Lima'; Destination = 'Chiclayo'; Cargo = 'Fertilizantes agricolas'; WeightKg = 15000; DepartureDate = $todayText
     InRoute = $true; VehicleId = $vehicle104.id; DriverId = $driver3.id; Email = $extra['DEMO_DRIVER3_EMAIL']
     Password = $extra['DEMO_DRIVER3_PASSWORD']; Token = $driver3Token; Start = 0.08; End = 0.40 }
)

$moving = foreach ($spec in $specs) {
  $trip = Ensure-InRouteTrip -Spec $spec -OpsToken $auth.OpsToken -DriverToken $spec.Token
  [pscustomobject]@{ Spec = $spec; Trip = $trip; Path = (Read-RoadPath -Origin $spec.Origin -Destination $spec.Destination); Token = $spec.Token }
}
foreach ($item in $moving) {
  Write-Output ("{0} {1} a {2}: {3}" -f $item.Trip.code, $item.Spec.Origin, $item.Spec.Destination, $item.Trip.status)
}
if ($SetupOnly) {
  # Deja a cada camión en su punto de partida para que el mapa no quede vacío.
  foreach ($item in $moving) {
    $point = Get-PointAlong -Path $item.Path -Fraction $item.Spec.Start
    $null = Invoke-RindeApi -GatewayUrl $gw -Method 'POST' -Path "/api/v1/trips/$($item.Trip.id)/locations" -Token $item.Token `
      -Body @{ points = @(@{ latitude = $point[1]; longitude = $point[0]; accuracyMeters = 8; recordedAt = [DateTime]::UtcNow.ToString('o') }) } `
      -ExpectedStatus @(202)
  }
  Write-Output 'Datos listos. Ejecute sin -SetupOnly para mover los camiones.'
  return
}

# Movimiento: cada camión recorre su tramo en la duración indicada y se queda al final.
$startedAt = [DateTime]::UtcNow
$deadline = $startedAt.AddMinutes($DurationMinutes)
Write-Output "Moviendo $($moving.Count) camiones cada $IntervalSeconds s durante $DurationMinutes min. Ctrl+C para detener."
while ($true) {
  $now = [DateTime]::UtcNow
  $elapsed = [Math]::Min(($now - $startedAt).TotalMinutes / $DurationMinutes, 1)
  foreach ($item in $moving) {
    $fraction = $item.Spec.Start + ($item.Spec.End - $item.Spec.Start) * $elapsed
    $point = Get-PointAlong -Path $item.Path -Fraction $fraction
    $body = @{ points = @(@{ latitude = $point[1]; longitude = $point[0]; accuracyMeters = 8; recordedAt = $now.ToString('o') }) }
    $res = Invoke-RindeApi -GatewayUrl $gw -Method 'POST' -Path "/api/v1/trips/$($item.Trip.id)/locations" -Token $item.Token `
      -Body $body -ExpectedStatus @(202, 401)
    if ($res.StatusCode -eq 401) {
      $item.Token = Get-SessionToken -Email $item.Spec.Email -Password $item.Spec.Password
      $null = Invoke-RindeApi -GatewayUrl $gw -Method 'POST' -Path "/api/v1/trips/$($item.Trip.id)/locations" -Token $item.Token `
        -Body $body -ExpectedStatus @(202)
    }
  }
  Write-Output ("{0:HH:mm:ss} avance {1:P0}" -f [DateTime]::Now, $elapsed)
  if ($now -ge $deadline) { $deadline = [DateTime]::MaxValue; Write-Output 'Recorrido completo; los camiones quedan en su último punto.' }
  Start-Sleep -Seconds $IntervalSeconds
}

param([Parameter(Mandatory=$true)][string]$Ssid,[Parameter(Mandatory=$true)][string]$Passphrase)
$ErrorActionPreference='Stop'
$pub=$null
function Output([string]$s){[Console]::Out.WriteLine($s);[Console]::Out.Flush()}
try{
 if($Passphrase.Length -lt 8){throw 'Passphrase too short'}
 [Windows.Devices.WiFiDirect.WiFiDirectAdvertisementPublisher, Windows.Devices.WiFiDirect, ContentType=WindowsRuntime] | Out-Null
 [Windows.Security.Credentials.PasswordCredential, Windows.Security.Credentials, ContentType=WindowsRuntime] | Out-Null
 $pub = New-Object Windows.Devices.WiFiDirect.WiFiDirectAdvertisementPublisher
 $ad = $pub.Advertisement
 $ad.IsAutonomousGroupOwnerEnabled = $true
 $ad.LegacySettings.IsEnabled = $true
 $ad.LegacySettings.Ssid = $Ssid
 $cred = New-Object Windows.Security.Credentials.PasswordCredential
 $cred.Password = $Passphrase
 $ad.LegacySettings.Passphrase = $cred
 $pub.Start()
 for($i=0;$i -lt 100;$i++){
  if([string]$pub.Status -eq 'Started'){break}
  Start-Sleep -Milliseconds 100
 }
 if([string]$pub.Status -ne 'Started'){throw ('GO not started: '+$pub.Status)}
 $ip=$null
 for($i=0;$i -lt 80 -and -not $ip;$i++){
  $ip=(Get-NetIPAddress -AddressFamily IPv4 -ErrorAction SilentlyContinue | Where-Object { $_.IPAddress -like '192.168.137.*' } | Select-Object -First 1 -ExpandProperty IPAddress)
  if(-not $ip){Start-Sleep -Milliseconds 150}
 }
 if(-not $ip){throw 'GO address not found'}
 Output ("GOIP "+$ip)
 while($true){$line=[Console]::In.ReadLine();if($line -eq $null -or $line.Trim() -eq 'stop'){break}}
}catch{Output ("ERR "+$_.Exception.Message)}
finally{if($pub -and [string]$pub.Status -eq 'Started'){try{$pub.Stop()}catch{}}}

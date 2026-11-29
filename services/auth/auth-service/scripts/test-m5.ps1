$base  = "http://localhost:8081"
$stamp = Get-Date -Format "yyyyMMddHHmmss"
$email = "test$stamp@example.com"
$pass  = "Passw0rd123"
$script:fail = 0

# Sends JSON and returns Status + Body without throwing on 4xx/5xx.
function Call($method, $path, $body) {
    $p = @{ Method = $method; Uri = "$base$path"; UseBasicParsing = $true; ContentType = "application/json" }
    if ($null -ne $body) { $p.Body = ($body | ConvertTo-Json -Compress) }
    try {
        $r = Invoke-WebRequest @p
        [pscustomobject]@{ Status = [int]$r.StatusCode; Body = $r.Content }
    } catch {
        $text = $null
        if ($_.ErrorDetails -and $_.ErrorDetails.Message) {
            $text = $_.ErrorDetails.Message                       # PowerShell 7
        } elseif ($_.Exception.Response) {
            # Windows PowerShell 5.1: read the response stream directly
            $reader = New-Object System.IO.StreamReader($_.Exception.Response.GetResponseStream())
            $text = $reader.ReadToEnd()
        }
        [pscustomobject]@{ Status = [int]$_.Exception.Response.StatusCode; Body = $text }
    }
}

function Check($name, $ok, $detail) {
    if ($ok) { Write-Host "PASS  $name" -ForegroundColor Green }
    else     { Write-Host "FAIL  $name  $detail" -ForegroundColor Red; $script:fail++ }
}

function Json($r) { if ($r.Body) { $r.Body | ConvertFrom-Json } }

# Decodes one base64url segment of a JWT (header or payload) into an object.
function Decode-JwtPart($segment) {
    $s = $segment.Replace('-', '+').Replace('_', '/')
    switch ($s.Length % 4) { 2 { $s += '==' } 3 { $s += '=' } }
    [Text.Encoding]::UTF8.GetString([Convert]::FromBase64String($s)) | ConvertFrom-Json
}

# True when an error body has every field the spec's Section 10 requires.
function Has-ErrorShape($r) {
    $j = Json $r
    if (-not $j) { return $false }
    $names = $j.PSObject.Properties.Name
    foreach ($f in "timestamp","status","code","message","path","correlationId","details") {
        if ($names -notcontains $f) { return $false }
    }
    return $true
}

Write-Host "`n--- Register ---"
$r = Call POST "/api/auth/register" @{ name="Test User"; email=$email; phone="9876543210"; password=$pass }
Check "register valid -> 201" ($r.Status -eq 201) "got $($r.Status)"
Check "register response has no password fields" ($r.Body -notmatch "(?i)password|hash") $r.Body

$r = Call POST "/api/auth/register" @{ name="Test User"; email=$email.ToUpper(); password=$pass }
Check "duplicate email, other case -> 409" ($r.Status -eq 409) "got $($r.Status)"
Check "duplicate code is AUTH_EMAIL_EXISTS" ((Json $r).code -eq "AUTH_EMAIL_EXISTS") $r.Body
Check "error body has the Section 10 shape" (Has-ErrorShape $r) $r.Body

$r = Call POST "/api/auth/register" @{ name="Weak"; email="weak$stamp@example.com"; password="abc123" }
Check "weak password -> 400" ($r.Status -eq 400) "got $($r.Status)"
Check "weak password code is VALIDATION_FAILED" ((Json $r).code -eq "VALIDATION_FAILED") $r.Body

$r = Call POST "/api/auth/register" @{ name="A"; email="not-an-email"; phone="123"; password=$pass }
Check "bad name/email/phone -> 400 with 3+ details" ($r.Status -eq 400 -and @((Json $r).details).Count -ge 3) $r.Body

$r = Call POST "/api/auth/register" @{ name="Sneaky"; email="sneaky$stamp@example.com"; password=$pass; role="ADMIN" }
Check "role ADMIN in body is ignored" ($r.Status -eq 201 -and (Json $r).role -eq "PASSENGER") $r.Body

Write-Host "`n--- Login ---"
$wrong   = Call POST "/api/auth/login" @{ email=$email; password="WrongPass123" }
$unknown = Call POST "/api/auth/login" @{ email="nobody$stamp@example.com"; password="WrongPass123" }
Check "wrong password -> 401" ($wrong.Status -eq 401) "got $($wrong.Status)"
Check "unknown email -> 401" ($unknown.Status -eq 401) "got $($unknown.Status)"
# Requires a real code first, so two blank bodies cannot pass this check.
Check "both failures return the same code + message" (
    (Json $wrong).code -and
    ((Json $wrong).code    -eq (Json $unknown).code) -and
    ((Json $wrong).message -eq (Json $unknown).message)
) "$($wrong.Body) | $($unknown.Body)"
Check "login failure code is AUTH_INVALID_CREDENTIALS" ((Json $wrong).code -eq "AUTH_INVALID_CREDENTIALS") $wrong.Body

$login = Call POST "/api/auth/login" @{ email=$email; password=$pass }
$t1 = Json $login
Check "login -> 200" ($login.Status -eq 200) "got $($login.Status)"
Check "login has access + refresh tokens, Bearer, 900" ($t1.accessToken -and $t1.refreshToken -and $t1.tokenType -eq "Bearer" -and $t1.expiresIn -eq 900) $login.Body
Check "refresh token is >= 43 chars" ($t1.refreshToken.Length -ge 43) "length $($t1.refreshToken.Length)"

Write-Host "`n--- Access token contents ---"
$h = Decode-JwtPart ($t1.accessToken -split '\.')[0]
$c = Decode-JwtPart ($t1.accessToken -split '\.')[1]
Check "header alg is RS256 and kid present" ($h.alg -eq "RS256" -and $h.kid) ($h | ConvertTo-Json -Compress)
Check "iss is tatkal-auth" ($c.iss -eq "tatkal-auth") $c.iss
Check "roles is an array containing PASSENGER" ((@($c.roles) -contains "PASSENGER") -and ($c.roles -isnot [string])) ($c.roles | ConvertTo-Json -Compress)
Check "exp - iat = 900" (($c.exp - $c.iat) -eq 900) "diff $($c.exp - $c.iat)"
Check "sub is a numeric user id, not the email" ($c.sub -match '^\d+$') $c.sub

Write-Host "`n--- Refresh and logout ---"
$ref = Call POST "/api/auth/refresh" @{ refreshToken=$t1.refreshToken }
$t2  = Json $ref
Check "refresh -> 200" ($ref.Status -eq 200) "got $($ref.Status)"
Check "new access AND refresh tokens differ" (($t2.accessToken -ne $t1.accessToken) -and ($t2.refreshToken -ne $t1.refreshToken)) ""

$reuse = Call POST "/api/auth/refresh" @{ refreshToken=$t1.refreshToken }
Check "reusing the old refresh token -> 401" ($reuse.Status -eq 401) "got $($reuse.Status)"
Check "reuse code is REFRESH_TOKEN_INVALID" ((Json $reuse).code -eq "REFRESH_TOKEN_INVALID") $reuse.Body

$out = Call POST "/api/auth/logout" @{ refreshToken=$t2.refreshToken }
Check "logout -> 204" ($out.Status -eq 204) "got $($out.Status)"
$after = Call POST "/api/auth/refresh" @{ refreshToken=$t2.refreshToken }
Check "refresh after logout -> 401" ($after.Status -eq 401) "got $($after.Status)"

$rand = Call POST "/api/auth/logout" @{ refreshToken="not-a-real-token" }
Check "logout with an unknown token -> 204" ($rand.Status -eq 204) "got $($rand.Status)"

$unk = Call POST "/api/auth/refresh" @{ refreshToken="not-a-real-token" }
Check "unknown and revoked tokens give the same body code" ((Json $unk).code -eq (Json $reuse).code -and (Json $unk).code) "$($unk.Body) | $($reuse.Body)"

$empty = Call POST "/api/auth/refresh" @{}
Check "refresh with empty body -> 400" ($empty.Status -eq 400) "got $($empty.Status)"

Write-Host "`n--- Parallel refresh (exactly one should win) ---"
$login2 = Json (Call POST "/api/auth/login" @{ email=$email; password=$pass })
$jobs = 1..2 | ForEach-Object {
    Start-Job -ArgumentList $base, $login2.refreshToken -ScriptBlock {
        param($b, $tok)
        try {
            [int](Invoke-WebRequest -Method POST -Uri "$b/api/auth/refresh" -ContentType "application/json" `
                -Body (@{ refreshToken = $tok } | ConvertTo-Json -Compress) -UseBasicParsing).StatusCode
        } catch { [int]$_.Exception.Response.StatusCode }
    }
}
$codes = $jobs | Wait-Job | Receive-Job
$jobs | Remove-Job
$wins = @($codes | Where-Object { $_ -eq 200 }).Count
Check "parallel refresh: exactly one 200" ($wins -eq 1) "codes: $($codes -join ', ')"

Write-Host "`n--- JWKS ---"
$j = Call GET "/.well-known/jwks.json" $null
Check "jwks -> 200" ($j.Status -eq 200) "got $($j.Status)"
Check "jwks has no private fields" ($j.Body -notmatch '"(d|p|q|dp|dq|qi)"\s*:') "PRIVATE KEY LEAK"
Check "jwks kid matches the token's kid" ($j.Body -match [regex]::Escape($h.kid)) "token kid: $($h.kid)"

Write-Host "`n--- Health ---"
$hl = Call GET "/actuator/health" $null
Check "health -> 200" ($hl.Status -eq 200) "got $($hl.Status)"

Write-Host ""
if ($script:fail -eq 0) { Write-Host "ALL TESTS PASSED" -ForegroundColor Green }
else { Write-Host "$script:fail TEST(S) FAILED" -ForegroundColor Red }
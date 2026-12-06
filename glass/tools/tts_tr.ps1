# Windows'un Türkçe sentez sesiyle (Microsoft Tolga, OneCore) WER test seti üretir.
# Yalnızca ölçüm verisi: gerçek kullanıcı sesi değildir. Çıktı: glass/tools/data/wer/synth/NN.wav
# Kullanım: powershell -ExecutionPolicy Bypass -File glass\tools\tts_tr.ps1
$ErrorActionPreference = "Stop"
$root = Split-Path -Parent $PSScriptRoot
$out = Join-Path $PSScriptRoot "data\wer\synth"
New-Item -ItemType Directory -Force $out | Out-Null

Add-Type -AssemblyName System.Runtime.WindowsRuntime
[Windows.Media.SpeechSynthesis.SpeechSynthesizer, Windows.Media.SpeechSynthesis, ContentType = WindowsRuntime] | Out-Null
[Windows.Storage.Streams.DataReader, Windows.Storage.Streams, ContentType = WindowsRuntime] | Out-Null

$asTask = ([System.WindowsRuntimeSystemExtensions].GetMethods() | Where-Object {
    $_.Name -eq 'AsTask' -and $_.GetParameters().Count -eq 1 -and $_.GetParameters()[0].ParameterType.Name -eq 'IAsyncOperation`1'
})[0]
function Await($op, [Type]$type) {
    $task = $asTask.MakeGenericMethod($type).Invoke($null, @($op))
    $task.Wait() | Out-Null
    $task.Result
}

$synth = New-Object Windows.Media.SpeechSynthesis.SpeechSynthesizer
$voice = [Windows.Media.SpeechSynthesis.SpeechSynthesizer]::AllVoices | Where-Object { $_.Language -eq 'tr-TR' } | Select-Object -First 1
if (-not $voice) { throw "Türkçe ses bulunamadı (Ayarlar > Saat ve dil > Konuşma)." }
$synth.Voice = $voice

$lines = Get-Content (Join-Path $root "shared\wer_sentences_tr.txt") -Encoding UTF8 | Where-Object { $_ -and -not $_.StartsWith("#") }
$i = 0
foreach ($line in $lines) {
    $i++
    $stream = Await ($synth.SynthesizeTextToStreamAsync($line)) ([Windows.Media.SpeechSynthesis.SpeechSynthesisStream])
    $reader = New-Object Windows.Storage.Streams.DataReader($stream.GetInputStreamAt(0))
    $size = [uint32]$stream.Size
    Await ($reader.LoadAsync($size)) ([uint32]) | Out-Null
    $bytes = New-Object byte[] $size
    $reader.ReadBytes($bytes)
    [System.IO.File]::WriteAllBytes((Join-Path $out ("{0:D2}.wav" -f $i)), $bytes)
}
"$i dosya: $out ($($voice.DisplayName))"

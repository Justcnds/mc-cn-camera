$ErrorActionPreference = "Stop"

$ProjectDir = $PSScriptRoot
$JdkBin = "C:\Program Files\Java\jdk-17.0.1\bin"
$Javac = Join-Path $JdkBin "javac.exe"
$JarTool = Join-Path $JdkBin "jar.exe"

$McRoot = "D:\mc\PCL全版本\.minecraft"
$McInstance = Join-Path $McRoot "versions\1.20.4-Fabric_0.17.2 拍摄建筑服务器"
$McIntermediary = Join-Path $McInstance ".fabric\remappedJars\minecraft-1.20.4-0.17.2\client-intermediary.jar"
$ProcessedMods = Join-Path $McInstance ".fabric\processedMods"
$ModsDir = Join-Path $McInstance "mods"
$LibRoot = Join-Path $McRoot "libraries"
$FabricApiJars = Get-ChildItem -Path $ProcessedMods -Filter "fabric-*.jar" | Select-Object -ExpandProperty FullName
$ModMenuJar = Get-ChildItem -LiteralPath $ModsDir -File | Where-Object { $_.Name -like "*modmenu*.jar" } | Select-Object -First 1 -ExpandProperty FullName
$CnHubJar = "E:\cursorProject\mc-cn-hub\build\libs\mc-cn-hub-shell.jar"
$MixinJar = Join-Path $LibRoot "net\fabricmc\sponge-mixin\0.16.3+mixin.0.8.7\sponge-mixin-0.16.3+mixin.0.8.7.jar"

$CompileJars = @(
    $CnHubJar,
    $ModMenuJar,
    $MixinJar,
    $McIntermediary,
    (Join-Path $LibRoot "net\fabricmc\fabric-loader\0.17.2\fabric-loader-0.17.2.jar"),
    (Join-Path $LibRoot "org\joml\joml\1.10.5\joml-1.10.5.jar"),
    (Join-Path $LibRoot "com\google\code\gson\gson\2.10.1\gson-2.10.1.jar"),
    (Join-Path $LibRoot "org\slf4j\slf4j-api\2.0.7\slf4j-api-2.0.7.jar"),
    (Join-Path $LibRoot "com\google\guava\guava\32.1.2-jre\guava-32.1.2-jre.jar"),
    (Join-Path $LibRoot "com\mojang\brigadier\1.2.9\brigadier-1.2.9.jar"),
    (Join-Path $LibRoot "com\mojang\datafixerupper\6.0.8\datafixerupper-6.0.8.jar"),
    (Join-Path $LibRoot "it\unimi\dsi\fastutil\8.5.12\fastutil-8.5.12.jar"),
    (Join-Path $LibRoot "org\lwjgl\lwjgl\3.3.2\lwjgl-3.3.2.jar"),
    (Join-Path $LibRoot "org\lwjgl\lwjgl-glfw\3.3.2\lwjgl-glfw-3.3.2.jar"),
    (Join-Path $LibRoot "org\lwjgl\lwjgl-opengl\3.3.2\lwjgl-opengl-3.3.2.jar"),
    (Join-Path $LibRoot "io\netty\netty-buffer\4.1.97.Final\netty-buffer-4.1.97.Final.jar"),
    (Join-Path $LibRoot "io\netty\netty-common\4.1.97.Final\netty-common-4.1.97.Final.jar")
) + $FabricApiJars

$ShellClasses = Join-Path $ProjectDir "build\shell-classes"
$LibsOut = Join-Path $ProjectDir "build\libs"
if (Test-Path -LiteralPath $ShellClasses) { Remove-Item -LiteralPath $ShellClasses -Recurse -Force }
New-Item -ItemType Directory -Path $ShellClasses -Force | Out-Null
New-Item -ItemType Directory -Path $LibsOut -Force | Out-Null

$Classpath = $CompileJars -join ";"
$Sources = Get-ChildItem -Path (Join-Path $ProjectDir "src\shell\java") -Recurse -Filter "*.java" |
    Select-Object -ExpandProperty FullName

Write-Host "[mc-cn-camera] Compiling $($Sources.Count) shell Java files..."
& $Javac --release 17 -encoding UTF-8 -proc:none -Xlint:unchecked -cp $Classpath -d $ShellClasses $Sources
if ($LASTEXITCODE -ne 0) {
    throw "Shell compilation failed with exit code $LASTEXITCODE"
}

$ResDir = Join-Path $ProjectDir "src\shell\resources"
Copy-Item -Path (Join-Path $ResDir "*") -Destination $ShellClasses -Recurse -Force

$ShellOnlyJar = Join-Path $LibsOut "mc-cn-camera-shell.jar"
$Manifest = Join-Path $ResDir "META-INF\MANIFEST.MF"
& $JarTool cfm $ShellOnlyJar $Manifest -C $ShellClasses .
if ($LASTEXITCODE -ne 0) { throw "Shell JAR packaging failed" }

& powershell -ExecutionPolicy Bypass -File (Join-Path $ProjectDir "build-hot.ps1")
if ($LASTEXITCODE -ne 0) { throw "Hot build failed" }

$BundleDir = Join-Path $ShellClasses "hot-bundle"
New-Item -ItemType Directory -Path $BundleDir -Force | Out-Null
Copy-Item -LiteralPath (Join-Path $LibsOut "mc-cn-camera-hot.jar") -Destination (Join-Path $BundleDir "mc-cn-camera-hot.jar") -Force

$OutJar = Join-Path $LibsOut "mc-cn-camera-1.0.0.jar"
& $JarTool cfm $OutJar $Manifest -C $ShellClasses .
if ($LASTEXITCODE -ne 0) { throw "Final mod JAR packaging failed" }

$InstalledJar = Join-Path $ModsDir "mc-cn-camera-1.0.0.jar"
try {
    Copy-Item -LiteralPath $OutJar -Destination $InstalledJar -Force
    Write-Host "[mc-cn-camera] Installed mod JAR to: $InstalledJar"
} catch {
    Write-Warning "[mc-cn-camera] Could not overwrite $InstalledJar (locked by running MC): $($_.Exception.Message)"
}

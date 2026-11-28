@echo off
rem 本地构建：默认走离线，因为依赖早就躺在 Gradle 缓存里，
rem 直连 maven.neoforged.net 在国内基本会超时。
rem
rem   build.bat            编公开版（base）
rem   build.bat personal   编自己的特供版（需要 common\src\edition\personal）
rem   build.bat clean      先清再编
setlocal

if "%JAVA_HOME%"=="" (
	echo [错误] 没有设置 JAVA_HOME。
	echo 这个项目要用 JDK 25 启动 Gradle（Loom 的要求），例如：
	echo     set JAVA_HOME=C:\path\to\jdk-25
	exit /b 1
)

if /i "%~1"=="clean" (
	call gradlew.bat clean build --offline
) else if "%~1"=="" (
	call gradlew.bat build --offline
) else (
	call gradlew.bat build --offline -Pedition=%~1
)

if errorlevel 1 exit /b 1

echo.
echo === 产物 ===
if exist fabric\build\libs\*.jar   dir /b fabric\build\libs\*.jar
if exist neoforge\build\libs\*.jar dir /b neoforge\build\libs\*.jar
endlocal

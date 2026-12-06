@echo off

if ("%JAVA_HOME%") == ("") GOTO ERROR1
echo JAVA_HOME is set to "%JAVA_HOME%"

if NOT EXIST "%JAVA_HOME%\bin\java.exe" GOTO ERROR2
REM Boot-image generation emits native code into growing buffers, so the builder's
REM peak is several times one method's code size. At the old 768M ceiling
REM X86BinaryAssembler.ensureSize OOMs on the 64-bit image (Java CI run
REM 46766952068). 2G leaves headroom.
IF ("%JNODE_MAXHEAP%") == ("") SET JNODE_MAXHEAP=2G
"%JAVA_HOME%\bin\java" -Xmx%JNODE_MAXHEAP% -Xms256M -jar core\lib\ant-launcher.jar -lib "%JAVA_HOME%\lib" -lib core\lib -f all\build.xml %*
GOTO :END

:ERROR1
echo ERROR: JAVA_HOME is not set.
GOTO :HELP

:ERROR2
echo ERROR: JAVA_HOME is set to a wrong value, was expecting "%JAVA_HOME%\bin\java.exe" to exist.
GOTO :HELP

:HELP
echo A typical java home is C:\Program Files\Java\jdk1.6.0 (or 'jdk1.6.1' ...)
pause
GOTO :END

:END

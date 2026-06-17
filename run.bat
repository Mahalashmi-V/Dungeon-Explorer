@echo off
setlocal
if not exist out mkdir out
javac -d out src\dungeonexplorer\DungeonExplorer.java
if errorlevel 1 exit /b 1
java -cp out dungeonexplorer.DungeonExplorer

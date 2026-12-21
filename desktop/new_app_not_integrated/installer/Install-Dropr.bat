@echo off
chcp 65001 >nul
title Instalátor Dropr 1.0.0
powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0Install-Dropr.ps1"
if errorlevel 1 pause

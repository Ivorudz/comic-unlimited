#!/bin/bash
# Prueba las reglas que juntan el progreso de dos teléfonos (ProgressMerge.swift). Necesita Swift para Linux (swiftc).
# En Android, las mismas reglas las prueba ProgressMergeTest.kt con el mismo casos.json.
set -e
cd "$(dirname "$0")/../.."
python3 tools/progreso/casos.py
T=$(mktemp -d); trap 'rm -rf $T' EXIT
swiftc -swift-version 5 -O ComicUnlimited/ProgressMerge.swift tools/progreso/main.swift -o $T/prueba
$T/prueba tools/progreso/casos.json

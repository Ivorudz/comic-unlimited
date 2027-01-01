#!/bin/bash
# Prueba las reglas que juntan el progreso de dos teléfonos (ProgressMerge.swift). Necesita Swift para Linux (swiftc).
# En Android, las mismas reglas las prueba ProgressMergeTest.kt con el mismo casos.json.
set -e
cd "$(dirname "$0")/../.."
python3 tools/progreso/casos.py
T=$(mktemp -d); trap 'rm -rf $T' EXIT
swiftc -swift-version 5 -O ComicUnlimited/ProgressMerge.swift tools/progreso/main.swift -o $T/prueba
$T/prueba tools/progreso/casos.json

# El guardado del iPhone entero, con un servidor de mentira: teléfono nuevo, volver a importar, dos cuentas…
mkdir $T/iphone; python3 tools/progreso/armar_iphone.py $T/iphone; cp tools/progreso/IPhone.swift $T/iphone/
swiftc -swift-version 5 -parse-as-library $T/iphone/*.swift -o $T/iphone/prueba 2> $T/avisos || { grep error $T/avisos; exit 1; }
# Con un nombre de archivo escribe lo que guardó, para ProgressItemsTest.kt (android/app/src/test/resources/progreso-iphone.json).
HOME=$T XDG_DATA_HOME=$T $T/iphone/prueba $T/iphone.json | tee $T/salida
! grep -q MAL $T/salida

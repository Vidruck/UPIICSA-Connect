#!/usr/bin/env bash
# Genera docs/HISTORIAL_COMMITS.md a partir del historial de Git de la rama actual (orden cronológico).
# Uso: bash scripts/generar-historial-commits.sh
set -euo pipefail

raiz="$(git rev-parse --show-toplevel)"
destino="$raiz/docs/HISTORIAL_COMMITS.md"
rama="$(git rev-parse --abbrev-ref HEAD)"

{
    echo "# Historial de Commits — UPIICSA-Connect"
    echo
    echo "Historial generado automáticamente con \`scripts/generar-historial-commits.sh\` desde la rama \`$rama\`."
    echo "Equivale al historial de *Version Control → Log* de Android Studio. Las fusiones (\`Fusionar …\`) corresponden a"
    echo "Pull Requests hacia \`dev\`; el alcance del mensaje (\`feat(android)\`, \`docs\`, etc.) indica el módulo afectado."
    echo
    echo "> Regenerar tras cada integración: \`bash scripts/generar-historial-commits.sh\`."
    echo
    echo "## Resumen"
    echo
    echo "| Dato | Valor |"
    echo "| :--- | :--- |"
    echo "| Commits totales | $(git rev-list --count HEAD) |"
    echo "| Fusiones (Pull Requests) | $(git rev-list --merges --count HEAD) |"
    echo "| Primer commit | $(git log --reverse --date=short --pretty='%ad' | head -1) |"
    echo "| Último commit | $(git log -1 --date=short --pretty='%ad') |"
    echo "| Etiquetas | $(git tag --list | tr '\n' ' ' | sed 's/ $//') |"
    echo
    echo "## Commits por tipo"
    echo
    echo "| Tipo | Cantidad |"
    echo "| :--- | ---: |"
    git log --pretty='%s' | sed -E 's/^([a-z]+)(\(.*\))?:.*/\1/; t; s/^Fusionar.*/merge/; t; s/.*/otro/' | sort | uniq -c | sort -rn \
        | awk '{ printf "| `%s` | %s |\n", $2, $1 }'
    echo
    echo "## Historial cronológico"
    echo
    echo "| # | Fecha | Hash | Etiqueta | Mensaje |"
    echo "| ---: | :--- | :--- | :--- | :--- |"
    n=0
    git log --reverse --date=short --pretty='%ad%x1f%h%x1f%D%x1f%s' | while IFS=$'\x1f' read -r fecha hash refs mensaje; do
        n=$((n + 1))
        etiqueta="$(echo "$refs" | grep -o 'tag: [^,]*' | sed 's/tag: //' | tr '\n' ' ' | sed 's/ $//' || true)"
        mensaje="${mensaje//|/\\|}"
        echo "| $n | $fecha | \`$hash\` | $etiqueta | $mensaje |"
    done
} > "$destino"

echo "Escrito $destino"

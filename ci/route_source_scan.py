"""Fail closed on unsupported application route-registration mechanisms."""
from pathlib import Path
import json
import re
import sys

UNSUPPORTED = {
    "functional RouterFunction": r"\b(RouterFunction|RouterFunctions|RouterFunctionMapping)\b",
    "custom HandlerMapping": r"\bHandlerMapping\b",
    "raw servlet registration": r"\b(HttpServlet|ServletRegistrationBean)\b",
    "WebMvcRegistrations": r"\bWebMvcRegistrations\b",
    "WebFlux routing": r"\b(WebFluxConfigurer|org\.springframework\.web\.reactive)\b",
}
MAPPING = re.compile(r"@(RequestMapping|GetMapping|PostMapping|PutMapping|PatchMapping|DeleteMapping)\b")


def main() -> None:
    root = Path(sys.argv[1])
    output = Path(sys.argv[2])
    mappings = []
    unsupported = []
    for path in sorted((root / "src/main").rglob("*")):
        if path.suffix not in {".java", ".kt"} or not path.is_file():
            continue
        text = path.read_text(encoding="utf-8")
        relative = path.relative_to(root).as_posix()
        for match in MAPPING.finditer(text):
            mappings.append({"file": relative, "annotation": match.group(1)})
        for description, pattern in UNSUPPORTED.items():
            if re.search(pattern, text):
                unsupported.append(f"{description}:{relative}")
    result = {
        "source_scan_version": 1,
        "mapping_annotations": mappings,
        "unsupported_registrations": unsupported,
    }
    output.parent.mkdir(parents=True, exist_ok=True)
    output.write_text(json.dumps(result, indent=2, sort_keys=True) + "\n", encoding="utf-8")
    print(json.dumps(result, sort_keys=True))
    if unsupported:
        raise SystemExit("Unsupported application route registration mechanism detected")


if __name__ == "__main__":
    main()

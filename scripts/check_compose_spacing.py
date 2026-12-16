"""Check fixed Compose space arguments. Dynamic system insets and control sizes stay independent."""
import re
import sys
from pathlib import Path

UI = Path(__file__).resolve().parents[1] / "app/src/main/kotlin/com/example/coupontracker/ui"
CALL = re.compile(r"\b(?:padding|absolutePadding|PaddingValues|spacedBy|Spacer)\s*\(")
DP = re.compile(r"(?<![\w.])\d+(?:\.\d+)?\.dp\b")


SIZE = re.compile(r"\.(?:height|width|size|requiredHeight|requiredWidth|requiredSize)\s*\(")


def arguments(text, start):
    depth = 1
    for token in re.finditer(r"[()]", text[start:]):
        depth += 1 if token[0] == "(" else -1
        if depth == 0:
            return text[start:start + token.start()]
    return ""


def literals(text):
    for call in CALL.finditer(text):
        start = call.end()
        body = arguments(text, start)
        if call[0].startswith("Spacer"):
            # A spacer can also draw artwork with independent dimensions.
            for size in SIZE.finditer(body):
                first = start + size.end()
                yield from DP.finditer(text, first, first + len(arguments(body, size.end())))
        else:
            yield from DP.finditer(text, start, start + len(body))


if __name__ == "__main__":
    example = """Modifier.heightIn(min = 39.dp).padding(
        end = if (shown) 6.dp else BrandSpacing.Inline)
        Spacer(Modifier.height(if (compact()) 8.dp else BrandSpacing.Sibling))
        Arrangement.spacedBy(BrandSpacing.Inline)
        Modifier.padding(insets).size(18.dp)"""
    assert [m[0] for m in literals(example)] == ["6.dp", "8.dp"]
    style = (UI / "theme/BrandStyleGuide.kt").read_text()
    scale = style.split("object BrandSpacing {", 1)[1].split("}", 1)[0]
    errors = [f"Off-grid token {v}" for v in re.findall(r"(\d+(?:\.\d+)?)\.dp", scale) if float(v) % 4]
    for path in sorted(UI.rglob("*.kt")):
        text = path.read_text()
        for match in literals(text):
            line = text.count("\n", 0, match.start()) + 1
            errors.append(f"{path.relative_to(UI)}:{line} use BrandSpacing for {match[0]}")
    if errors:
        sys.exit("\n".join(errors))
    print("Compose spacing checks passed")

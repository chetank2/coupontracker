"""Audit Compose roles and component ownership without an Android dependency."""
import re
import sys
from pathlib import Path

UI = Path(__file__).resolve().parents[1] / "app/src/main/kotlin/com/example/coupontracker/ui"
NON_CODE = re.compile(
    r'//[^\n]*|/\*.*?\*/|""".*?"""|"(?:\\.|[^"\\])*"|^\s*import\s+[^\n]+',
    re.S | re.M,
)
FIXED = re.compile(
    r"(?<![\w.])(?:\d+(?:\.\d+)?|\(\s*-?\d+(?:\.\d+)?\s*\))\s*\.\s*(?:dp|sp)\b"
    r"|\bColor\s*(?:\(\s*(?:0[xX]|\d)|\.\s*(?:Black|White|Red|Green|Blue|Gray|Yellow|Cyan|Magenta)\b)"
    r"|\b(?:RoundedCornerShape|TextStyle)\s*\(\s*\d"
    r"|\b(?:Button|OutlinedButton)\s*\([^{}\n]*?\)\s*\{\s*Text\([^{}]*?\)\s*}"
    r"|\balpha\s*(?:=|\()\s*\d+(?:\.\d+)?f\b"
)
OWNERS = {
    "FlowRow": "components/BrandLayout.kt",
    "FilledTonalIconButton": "components/BrandIconButton.kt",
    "FilterChip": "components/BrandFilterChip.kt",
    "BasicTextField": "components/BrandTextField.kt",
}
CONTROLS = re.compile(r"\b(" + "|".join(OWNERS) + r")\s*\(")


def code(text):
    return NON_CODE.sub(lambda m: "\n" * m[0].count("\n") + " ", text)


def violations(path, text):
    for match in FIXED.finditer(text):
        yield match
    for match in CONTROLS.finditer(text):
        if path != OWNERS[match[1]]:
            yield match


def unused_roles(definitions, consumers):
    for group, body in re.findall(r"object\s+(\w+)\s*\{([^}]*)}", definitions):
        for member in re.findall(r"\bval\s+(\w+)\s*=", body):
            if not re.search(rf"\b{group}\s*\.\s*{member}\b", consumers):
                yield f"Unused role {group}.{member}"


def self_test():
    for snippet in (
        "Modifier.heightIn(min = if (compact)\n 39.dp else BrandDimensions.FormField)",
        "Spacer(Modifier.width(8.dp))", "fontSize = 12.sp", "Color(\n0xff888888)",
        "RoundedCornerShape(12)", "FilledTonalIconButton\n(", "FlowRow(",
        "Button(onClick = action) { Text(label) }", "ink.copy(alpha = 0.3f)", "FilterChip(",
    ):
        assert list(violations("screen.kt", code(snippet))), snippet
    good = '''import androidx.compose.ui.unit.dp
        // 1.dp
        /* FilterChip( */ Text("Color.White")
        Modifier.padding(insets).height(size.toDp()).width(geometry.dp)
        Text(label, color = MaterialTheme.colorScheme.primary)
        Modifier.padding(BrandSpacing.Inline)'''
    assert not list(violations("screen.kt", code(good)))
    assert not list(violations(OWNERS["FlowRow"], "FlowRow("))
    assert list(unused_roles("object A { val B = 0.dp }", code("// A.B")))


if __name__ == "__main__":
    self_test()
    style = (UI / "theme/BrandStyleGuide.kt").read_text()
    scale = code(style).split("object BrandSpacing {", 1)[1].split("}", 1)[0]
    errors = [f"Off-grid token {v}" for v in re.findall(r"(\d+(?:\.\d+)?)\.dp", scale) if float(v) % 4]
    sources = []
    for path in sorted(UI.rglob("*.kt")):
        raw = path.read_text()
        if path.parent == UI / "theme" or "androidx.compose." not in raw:
            continue
        text = code(raw)
        sources.append(text)
        name = path.relative_to(UI).as_posix()
        for match in violations(name, text):
            line = text.count("\n", 0, match.start()) + 1
            errors.append(f"{name}:{line} use Brand roles for {match[0]}")
    errors.extend(unused_roles(code((UI / "theme/BrandDimensions.kt").read_text()), "\n".join(sources)))
    if errors:
        sys.exit("\n".join(errors))
    print(f"Compose spacing and ownership checks passed across {len(sources)} files")

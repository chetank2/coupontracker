"""Audit Android style roles and control ownership without an Android dependency."""
import re
import sys
import xml.etree.ElementTree as ET
from pathlib import Path

MAIN = Path(__file__).resolve().parents[1] / "app/src/main"
UI = MAIN / "kotlin/com/example/coupontracker/ui"
RES = MAIN / "res"
NON_CODE = re.compile(
    r'//[^\n]*|/\*.*?\*/|""".*?"""|"(?:\\.|[^"\\])*"|^\s*import\s+[^\n]+',
    re.S | re.M,
)
FIXED = re.compile(
    r"(?<![\w.])(?:\d+(?:\.\d+)?|\(\s*-?\d+(?:\.\d+)?\s*\))\s*\.\s*(?:dp|sp)\b"
    r"|\bColor\s*(?:\(\s*(?:0[xX]|\d)|\.\s*(?:Black|White|Red|Green|Blue|Gray|Yellow|Cyan|Magenta|parseColor|[A-Z_]{2,})\b)"
    r"|\b(?:RoundedCornerShape|CutCornerShape|TextStyle)\s*\(|\b(?:FontWeight\s*\.|CircleShape\b)"
    r"|\b(?:alpha|heightFraction|durationMillis)\s*(?:=|\()\s*\d+(?:\.\d+)?[fF]?\b"
    r"|\b(?:tween|rotate|aspectRatio|fillMaxHeight|fillMaxWidth|Stroke)\s*\(\s*(?:width\s*=\s*)?-?\d+(?:[._]\d+)*[fF]?(?![\w.]|\s*\*)"
    r"|\bandroid\.R\.color\."
)
SHARED = "components/BrandControls.kt"
OWNERS = {
    "FlowRow": "components/BrandLayout.kt",
    "FilledTonalIconButton": "components/BrandIconButton.kt",
    "FilterChip": "components/BrandFilterChip.kt",
    "BasicTextField": "components/BrandTextField.kt",
    "Card": "components/BrandComponents.kt",
    **dict.fromkeys(("Button", "IconButton", "OutlinedTextField", "AssistChip", "Switch",
                     "DropdownMenuItem", "FloatingActionButton", "ExtendedFloatingActionButton"), SHARED),
    **dict.fromkeys(("TextButton", "OutlinedButton", "ElevatedButton", "FilledTonalButton",
                     "FilledIconButton", "OutlinedIconButton", "ElevatedCard", "OutlinedCard",
                     "TextField", "InputChip", "SuggestionChip", "SmallFloatingActionButton",
                     "LargeFloatingActionButton", "combinedClickable", "toggleable"), None),
}
# Material handles calendar traversal, drag/keyboard progress and checkbox indication.
# Bound exceptions to one themed invocation each. Radio interaction belongs to its row.
NATIVE = {
    "DatePicker": ("components/UnifiedCouponForm.kt", r"state = datePickerState\s*\)"),
    "Slider": ("review/UserCropScreen.kt", r"value = value,\s*onValueChange = onValueChange,\s*modifier = Modifier\.weight\(1f\)\.heightIn\(min = BrandDimensions\.TouchTarget\)"),
    "Checkbox": ("modelsettings/LicenseGateScreen.kt", r"checked = agreedToTerms,\s*onCheckedChange = \{ agreedToTerms = it }\s*\)"),
    "RadioButton": ("modelsettings/CouponModelPicker.kt", r"role == option, onClick = null, enabled = idle\)"),
}
# Custom faces draw from the same source as their single interactive parent.
CUSTOM = {
    "clickable": {"components/CouponCard.kt", "components/VaultTicket.kt"},
    "selectable": {"components/ThemeSelector.kt", "home/HomeScreen.kt"},
}
CONTROLS = re.compile(r"\b(" + "|".join([*OWNERS, *NATIVE, *CUSTOM]) + r")\s*[(\{]")
VISUAL_XML = re.compile(r"(?:#[a-f\d]{6,8}|@android:color/\w+|(?:[1-9]\d*(?:\.\d+)?|0\.\d+)(?:dp|sp))$", re.I)


def code(text):
    aliases = re.findall(r"^\s*import\s+(?:[\w.]+)\.(\w+)\s+as\s+(\w+)", text, re.M)
    text = NON_CODE.sub(lambda m: "\n" * m[0].count("\n") + " ", text)
    for name, alias in aliases:
        text = re.sub(rf"\b{alias}\b", name, text)
    return text


def violations(path, text):
    yield from FIXED.finditer(text)
    native = set()
    for match in CONTROLS.finditer(text):
        control = match[1]
        if control in NATIVE:
            owner, signature = NATIVE[control]
            if path != owner or control in native or not re.match(r"\s*" + signature, text[match.end():]):
                yield match
            native.add(control)
        elif control in CUSTOM:
            head = text[match.end():match.end() + 160]
            shared = re.match(r"\s*(?:selected = isSelected, |selected, )?(?:interactionSource = )?"
                              r"(?:source|interactionSource),\s*indication = null,", head)
            if path not in CUSTOM[control] or not shared:
                yield match
        elif path != OWNERS[control]:
            yield match


def unused_roles(definitions, consumers):
    for group, body in re.findall(r"object\s+(\w+)\s*\{([^}]*)}", definitions):
        for member in re.findall(r"\bval\s+(\w+)\s*=", body):
            if not re.search(rf"\b{group}\s*\.\s*{member}\b", consumers):
                yield f"Unused role {group}.{member}"


def resource_errors(style):
    for path in sorted(RES.glob("*/*.xml")):
        if path.parent.name == "drawable":
            if ET.parse(path).getroot().tag not in {"shape", "layer-list"}:
                continue  # Vector paths and launcher artwork own their intrinsic geometry and ink.
        elif path.parent.name != "layout" and path.name not in {"themes.xml", "styles.xml"}:
            continue
        for node in ET.parse(path).iter():
            for value in [*node.attrib.values(), (node.text or "").strip()]:
                if VISUAL_XML.fullmatch(value):
                    yield f"{path.relative_to(RES)} use a resource role for {value}"
    # The XML palettes are consumed even when there is no Compose runtime (RemoteViews).
    pairs = dict(primary="Accent", primary_variant="AccentVariant", on_primary="OnAccent",
                 background="Background", surface="Surface", secondary="AccentContainer",
                 secondary_variant="SurfaceVariant", on_surface="OnSurface",
                 on_surface_variant="OnSurfaceVariant", text_tertiary="Muted", stroke="Stroke",
                 divider="Divider", success="Success", warning="Warning", error="Error",
                 error_container="ErrorContainer", info="Info")
    for folder, theme in (("values", "Light"), ("values-night", "Dark")):
        palette = style.split(f"val {theme} = Palette(", 1)[1].split("\n    )", 1)[0]
        xml = {e.get("name"): e.text for e in ET.parse(RES / folder / "colors.xml").getroot()}
        for name, field in pairs.items():
            match = re.search(rf"\b{field} = Color\(0xFF([A-F\d]{{6}})\)", palette)
            if not match or xml.get(name) != "#" + match[1]:
                yield f"{folder}/colors.xml {name} must match BrandColors.{theme}.{field}"
    dims = {e.get("name"): e.text for e in ET.parse(RES / "values/dimens.xml").getroot()}
    for name, alias in dict(base="inline", medium="sibling", large="edge", xlarge="major").items():
        if dims.get("spacing_" + name) != "@dimen/spacing_" + alias:
            yield f"Alias spacing_{name} to spacing_{alias}"
    dimensions = (UI / "theme/BrandDimensions.kt").read_text()
    for name, field in dict(button_height="PrimaryAction", ticket_radius="CardRadius").items():
        if not re.search(rf"val {field} = {dims[name][:-2]}\.dp\b", dimensions):
            yield f"{name} must match BrandDimensions.{field}"


def self_test():
    for snippet in (
        "Modifier.heightIn(min = if (compact)\n 39.dp else BrandDimensions.FormField)",
        "Spacer(Modifier.width(8.dp))", "fontSize = 12.sp", "Color(\n0xff888888)",
        "RoundedCornerShape(12)", "FilledTonalIconButton\n(", "FlowRow(",
        "Button(onClick = action) { Text(label) }", "ink.copy(alpha = 0.3f)", "FilterChip(",
        "import androidx.compose.material3.Button as Raw\nRaw(onClick = save)",
        "import androidx.compose.ui.graphics.Color as Ink\nInk.Green",
        "OutlinedButton(\n onClick = click, modifier = state\n) { Icon(...) }",
        "androidx.compose.material3.TextButton(\n onClick = click)", "Modifier.clickable { }",
        "Modifier.selectable(true, onClick = save)", "Modifier.toggleable(value = flag)",
        "Color.parseColor(\"#abc\")", "android.R.color.white", "Color.WHITE",
        "fontWeight = FontWeight.Medium", "Modifier.rotate(-18f)", "tween(1_500)",
        "Stroke(width = 4f)", "heightFraction = 0.6f", "Modifier.fillMaxWidth(0.3f)",
        *(name + "(" for name in [*OWNERS, *NATIVE]),
    ):
        assert list(violations("screen.kt", code(snippet))), snippet
    good = '''import androidx.compose.ui.unit.dp
        // 1.dp
        /* FilterChip( */ Text("Color.White")
        Modifier.padding(insets).height(size.toDp()).width(geometry.dp)
        Text(label, color = MaterialTheme.colorScheme.primary)
        Modifier.padding(BrandSpacing.Inline)
        BrandAction(onClick = save) { Text(label) }
        Stroke(width = 2 * BrandInteraction.FocusWidth.toPx())'''
    assert not list(violations("screen.kt", code(good)))
    assert not list(violations(OWNERS["FlowRow"], "FlowRow("))
    assert not list(violations(SHARED, "Button("))
    assert list(violations("components/VaultTicket.kt", "Modifier.clickable(onClick = save)"))
    assert list(violations(NATIVE["RadioButton"][0], "RadioButton(role == option, onClick = choose)"))
    assert list(unused_roles("object A { val B = 0.dp }", code("// A.B")))
    assert all(VISUAL_XML.fullmatch(v) for v in ("#FF99CC00", "12dp", "14sp", "@android:color/black"))
    assert not any(VISUAL_XML.fullmatch(v) for v in ("0dp", "@color/on_media", "@dimen/spacing_edge"))


if __name__ == "__main__":
    self_test()
    style = (UI / "theme/BrandStyleGuide.kt").read_text()
    scale = code(style).split("object BrandSpacing {", 1)[1].split("}", 1)[0]
    errors = [f"Off-grid token {v}" for v in re.findall(r"(\d+(?:\.\d+)?)\.dp", scale) if float(v) % 4]
    sources = []
    paths = [*sorted(UI.rglob("*.kt")), UI.parent / "widget/CouponWidgetProvider.kt"]
    for path in paths:
        raw = path.read_text()
        if path.parent == UI / "theme":
            continue
        text = code(raw)
        sources.append(text)
        name = path.relative_to(UI.parent).as_posix().removeprefix("ui/")
        for match in violations(name, text):
            line = text.count("\n", 0, match.start()) + 1
            errors.append(f"{name}:{line} use Brand roles for {match[0]}")
    errors.extend(unused_roles(code((UI / "theme/BrandDimensions.kt").read_text()), "\n".join(sources)))
    errors.extend(resource_errors(style))
    if errors:
        sys.exit("\n".join(errors))
    print(f"Android style and ownership checks passed across {len(sources)} Kotlin files and visual XML")

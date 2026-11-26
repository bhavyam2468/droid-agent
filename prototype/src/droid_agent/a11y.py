"""Android Accessibility / UIAutomator XML tree parser."""

from __future__ import annotations

import re
import xml.etree.ElementTree as ET
from dataclasses import dataclass

_BOUNDS_RE = re.compile(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]")
_EDITABLE_CLASS_TOKENS = (
    "edittext",
    "autocompletetextview",
    "searchautocomplete",
    "urlbar",
    "textinput",
)
_INPUT_ID_TOKENS = (
    "url_bar",
    "search_src_text",
    "search_box",
    "search_edit",
    "search_input",
    "input_text",
    "edit_text",
    "text_input",
)


@dataclass(frozen=True)
class UIElement:
    index: int
    class_name: str
    text: str
    content_desc: str
    resource_id: str
    bounds: tuple[int, int, int, int]
    center: tuple[int, int]
    clickable: bool
    editable: bool
    scrollable: bool
    checkable: bool
    checked: bool
    focused: bool

    @property
    def short_class(self) -> str:
        return self.class_name.rsplit(".", 1)[-1] if self.class_name else "View"

    @property
    def short_id(self) -> str:
        if "/" in self.resource_id:
            return self.resource_id.split("/", 1)[1]
        return self.resource_id

    @property
    def label(self) -> str:
        parts: list[str] = []
        if self.text:
            parts.append(self.text)
        if self.content_desc and self.content_desc != self.text:
            parts.append(self.content_desc)
        return " | ".join(parts)

    def format_line(self) -> str:
        tags: list[str] = [self.short_class]
        if self.editable:
            tags.append("editable")
        if self.clickable:
            tags.append("clickable")
        if self.scrollable:
            tags.append("scrollable")
        if self.checkable:
            tags.append("checked" if self.checked else "unchecked")
        if self.focused:
            tags.append("focused")

        label = f'"{self.label}"' if self.label else "(no text)"
        id_part = f" id={self.short_id}" if self.short_id else ""
        return f"[{self.index}] ({', '.join(tags)}) {label}{id_part} @{self.center}"


def _parse_bounds(bounds_str: str) -> tuple[int, int, int, int] | None:
    match = _BOUNDS_RE.search(bounds_str or "")
    if not match:
        return None
    x1, y1, x2, y2 = (int(g) for g in match.groups())
    if x2 <= x1 or y2 <= y1:
        return None
    return (x1, y1, x2, y2)


def _is_true(node: ET.Element, attr: str) -> bool:
    return node.attrib.get(attr, "false").lower() == "true"


def _is_editable(node: ET.Element) -> bool:
    cls = (node.attrib.get("class") or "").lower()
    if any(tok in cls for tok in _EDITABLE_CLASS_TOKENS):
        return True
    if _is_true(node, "editable") or _is_true(node, "password"):
        return True
    res_id = (node.attrib.get("resource-id") or "").lower()
    if _is_true(node, "focusable") and any(tok in res_id for tok in _INPUT_ID_TOKENS):
        return True
    return False


def _collect_descendant_labels(node: ET.Element) -> list[str]:
    labels: list[str] = []
    seen: set[str] = set()
    for child in node.iter():
        for attr in ("text", "content-desc"):
            val = (child.attrib.get(attr) or "").strip()
            if val and val not in seen:
                seen.add(val)
                labels.append(val)
    return labels


def parse_ui_tree(xml_str: str, include_static_text: bool = True) -> list[UIElement]:
    """Parse UIAutomator XML into a clean, numbered list of UIElements."""
    if not xml_str or not xml_str.strip():
        return []

    root = ET.fromstring(xml_str)
    elements: list[UIElement] = []

    def visit(node: ET.Element, inside_clickable: bool) -> None:
        if node.tag == "node":
            if node.attrib.get("visible-to-user", "true").lower() == "false":
                return

            bounds = _parse_bounds(node.attrib.get("bounds", ""))
            if bounds is None:
                return

            clickable = _is_true(node, "clickable") or _is_true(node, "long-clickable")
            editable = _is_editable(node)
            scrollable = _is_true(node, "scrollable")
            checkable = _is_true(node, "checkable")
            checked = _is_true(node, "checked")
            focused = _is_true(node, "focused")

            raw_text = (node.attrib.get("text") or "").strip()
            raw_desc = (node.attrib.get("content-desc") or "").strip()
            resource_id = (node.attrib.get("resource-id") or "").strip()
            class_name = (node.attrib.get("class") or "").strip()

            interactive = clickable or editable or scrollable or checkable
            has_label = bool(raw_text or raw_desc)

            # Aggregate child text if an interactive container lacks its own label.
            text = raw_text
            content_desc = raw_desc
            if interactive and not has_label:
                descendant_labels = _collect_descendant_labels(node)
                if descendant_labels:
                    text = " | ".join(descendant_labels[:4])

            should_include = interactive or (
                include_static_text and has_label and not inside_clickable
            )

            if should_include and (text or content_desc or editable or scrollable):
                x1, y1, x2, y2 = bounds
                cx, cy = (x1 + x2) // 2, (y1 + y2) // 2
                elements.append(
                    UIElement(
                        index=len(elements),
                        class_name=class_name,
                        text=text,
                        content_desc=content_desc,
                        resource_id=resource_id,
                        bounds=bounds,
                        center=(cx, cy),
                        clickable=clickable,
                        editable=editable,
                        scrollable=scrollable,
                        checkable=checkable,
                        checked=checked,
                        focused=focused,
                    )
                )

            next_inside_clickable = inside_clickable or (clickable and not editable)
            for child in node:
                visit(child, next_inside_clickable)
            return

        for child in node:
            visit(child, inside_clickable)

    visit(root, inside_clickable=False)
    return elements


def format_elements_for_llm(elements: list[UIElement], max_items: int = 80) -> str:
    """Format parsed UIElements as a compact numbered list for LLM prompts."""
    if not elements:
        return "(no interactive or labeled UI elements detected on screen)"
    lines = [el.format_line() for el in elements[:max_items]]
    if len(elements) > max_items:
        lines.append(f"... ({len(elements) - max_items} more elements truncated)")
    return "\n".join(lines)

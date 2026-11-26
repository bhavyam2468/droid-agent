"""Tests for accessibility tree parsing and formatting."""

from droid_agent.a11y import format_elements_for_llm, parse_ui_tree

SAMPLE_XML = """<?xml version='1.0' encoding='UTF-8' standalone='yes' ?>
<hierarchy rotation="0">
  <node index="0" text="" resource-id="" class="android.widget.FrameLayout" bounds="[0,0][1080,1920]" clickable="false">
    <node index="0" text="" resource-id="com.ubercab:id/where_to_btn" class="android.view.ViewGroup" content-desc="" clickable="true" bounds="[48,300][1032,440]">
      <node index="0" text="Where to?" resource-id="com.ubercab:id/title" class="android.widget.TextView" clickable="false" bounds="[80,330][500,410]" />
    </node>
    <node index="1" text="" resource-id="com.ubercab:id/dest_input" class="android.widget.EditText" clickable="true" focused="true" bounds="[48,460][1032,580]" />
    <node index="2" text="Hidden" class="android.widget.TextView" visible-to-user="false" bounds="[0,0][100,100]" />
    <node index="3" text="Zero" class="android.widget.TextView" bounds="[100,100][100,100]" />
    <node index="4" text="Saved Places" class="android.widget.TextView" clickable="false" bounds="[48,620][400,680]" />
  </node>
</hierarchy>
"""


def test_parse_ui_tree_aggregates_child_labels_and_filters_invalid():
    elements = parse_ui_tree(SAMPLE_XML)
    assert len(elements) == 3

    where_to = elements[0]
    assert where_to.text == "Where to?"
    assert where_to.clickable is True
    assert where_to.center == (540, 370)
    assert where_to.short_id == "where_to_btn"

    edit = elements[1]
    assert edit.editable is True
    assert edit.focused is True
    assert edit.center == (540, 520)

    label = elements[2]
    assert label.text == "Saved Places"
    assert label.clickable is False


def test_format_elements_for_llm():
    elements = parse_ui_tree(SAMPLE_XML)
    formatted = format_elements_for_llm(elements)
    assert '[0] (ViewGroup, clickable) "Where to?" id=where_to_btn @(540, 370)' in formatted
    assert "[1] (EditText, editable, clickable, focused) (no text) id=dest_input @(540, 520)" in formatted
    assert '[2] (TextView) "Saved Places" @(224, 650)' in formatted

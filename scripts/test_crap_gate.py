import os
import sys
import tempfile
import unittest

sys.path.insert(0, os.path.dirname(__file__))
import crap_gate  # noqa: E402

REPORT = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<report name="core">
  <package name="x">
    <class name="x/Data" sourcefilename="Data.kt">
      <method name="&lt;init&gt;" desc="()V" line="3">
        <counter type="INSTRUCTION" missed="0" covered="5"/>
        <counter type="COMPLEXITY" missed="0" covered="1"/>
      </method>
      <method name="equals" desc="(Ljava/lang/Object;)Z" line="3">
        <counter type="INSTRUCTION" missed="30" covered="0"/>
        <counter type="COMPLEXITY" missed="5" covered="0"/>
      </method>
      <method name="toString" desc="()Ljava/lang/String;" line="9">
        <counter type="INSTRUCTION" missed="10" covered="0"/>
        <counter type="COMPLEXITY" missed="3" covered="0"/>
      </method>
    </class>
    <class name="x/Logic" sourcefilename="Logic.kt">
      <method name="simple" desc="()V" line="5">
        <counter type="INSTRUCTION" missed="0" covered="8"/>
        <counter type="COMPLEXITY" missed="0" covered="2"/>
      </method>
      <method name="filtered" desc="()V" line="6">
        <counter type="COMPLEXITY" missed="0" covered="1"/>
      </method>
    </class>
  </package>
</report>
"""


def write(text: str) -> str:
    handle = tempfile.NamedTemporaryFile("w", suffix=".xml", delete=False)
    handle.write(text)
    handle.close()
    return handle.name


class CrapFormulaTest(unittest.TestCase):
    def test_full_coverage_gives_the_complexity(self):
        self.assertEqual(crap_gate.Unit("m", 1, 3, 1.0).crap, 3.0)

    def test_no_coverage_gives_square_plus_complexity(self):
        self.assertEqual(crap_gate.Unit("m", 1, 3, 0.0).crap, 12.0)

    def test_half_coverage(self):
        self.assertAlmostEqual(crap_gate.Unit("m", 1, 2, 0.5).crap, 2.5)


class GateTest(unittest.TestCase):
    def test_skips_generated_data_class_methods_only(self):
        units = crap_gate.units_of(crap_gate.parse(write(REPORT)))
        names = sorted(u.name for u in units)
        self.assertEqual(names, ["x.Data.<init>", "x.Data.toString", "x.Logic.simple"])

    def test_fails_when_a_hand_written_unit_is_at_the_threshold(self):
        self.assertEqual(crap_gate.main(["--threshold", "4", write(REPORT)]), 1)

    def test_passes_when_all_units_are_below_the_threshold(self):
        self.assertEqual(crap_gate.main(["--threshold", "13", write(REPORT)]), 0)

    def test_missing_report_gives_exit_code_2(self):
        self.assertEqual(crap_gate.main(["/no/such/report.xml"]), 2)

    def test_empty_report_gives_exit_code_2(self):
        self.assertEqual(crap_gate.main([write('<report name="e"></report>')]), 2)


if __name__ == "__main__":
    unittest.main()

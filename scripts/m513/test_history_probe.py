from pathlib import Path
import os
from xml.etree import ElementTree
import subprocess
import tempfile
import unittest

import history_probe
import matched


class HistoryProbeTest(unittest.TestCase):
    conversation = "C-history"
    def setUp(self):
        self.turns = history_probe.schedule()
        self.pairs = matched.plan()[::3]

    def test_frozen_history_and_limits(self):
        expected = (history_probe.HERE / "history.sha256").read_text().strip()
        self.assertEqual(history_probe.digest(self.turns), expected)
        self.assertEqual(len(self.turns), 12)
        self.assertEqual(len({t["id"] for t in self.turns}), 12)
        self.assertTrue(all(t["question"] and t["expected"] for t in self.turns))

    def test_history_and_repeated_evidence(self):
        mt = self.turns
        self.assertEqual({(t["arm"], t["conversation"]) for t in mt}, {("C", self.conversation)})
        self.assertEqual(len({t["question"] for t in mt[:8]}), 8)
        self.assertTrue(all(t["requiredPages"] for t in mt[8:]))
        self.assertEqual([t["question"] for t in mt[8:10]], [t["question"] for t in mt[10:]])
        self.assertFalse({t["question"] for t in mt[8:]} & {g["question"] for g in self.pairs})

    def test_production_social_and_budget_classifiers(self):
        # OutputBudget now depends on Spring AI messages and TurnBudget.
        report = history_probe.HERE.parents[2] / "backend/target/surefire-reports/TEST-com.psar.ai.ChatControllerTest.xml"
        cp = ElementTree.parse(report).find('./properties/property[@name="java.class.path"]').get("value")
        src = history_probe.HERE.parents[2] / "backend/src/main/java/com/psar/ai/service/chat"
        with tempfile.TemporaryDirectory() as tmp:
            probe = Path(tmp) / "Probe.java"
            probe.write_text("""
package com.psar.ai.service.chat;
class Probe {
    public static void main(String[] args) throws Exception {
        for (var row : new java.io.BufferedReader(new java.io.InputStreamReader(System.in)).lines().toList()) {
            var p = row.split("\\t");
            System.out.println(LocalReplies.answer(p[1], p[0]) == null ? OutputBudget.classify(p[1]) : "LOCAL");
        }
    }
}
""")
            subprocess.run(["javac", "-proc:none", "-cp", cp, "-d", tmp, src / "LocalReplies.java",
                            src / "OutputBudget.java", probe], check=True)
            cases = self.pairs + self.turns[:8]
            rows = "".join(t["lang"] + "\t" + t["question"] + "\n" for t in cases)
            result = subprocess.run(["java", "-cp", tmp + os.pathsep + cp, "com.psar.ai.service.chat.Probe"],
                                    input=rows, text=True, stdout=subprocess.PIPE, check=True)
            kinds = result.stdout.splitlines()
            self.assertEqual(kinds[:18], ["LOCAL"] * 6 + ["SIMPLE"] * 6 + ["COMPARISON"] * 6)
            self.assertNotIn("LOCAL", kinds[18:])
            self.assertEqual(kinds[30:], ["SIMPLE"] * 2 + ["COMPARISON"] + ["COMPLEX"] * 5)

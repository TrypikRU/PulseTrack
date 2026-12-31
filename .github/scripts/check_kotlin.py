"""Check ktlint and Detekt Checkstyle reports produced by CI."""

import os
import re
import xml.etree.ElementTree as ET
from collections import defaultdict
from pathlib import Path


def findings(root):
    groups = defaultdict(list)
    for file in ET.parse(root / "detekt.xml").iter("file"):
        path = os.path.relpath(root / file.attrib["name"], root)
        for error in file.iter("error"):
            rule = error.attrib["source"]
            message = error.attrib["message"].replace(str(root) + os.sep, "")
            # A shorter method can still exceed the threshold. Compare the
            # measured value separately, retaining the method and threshold.
            score = 0
            if rule in {"detekt.LongMethod", "detekt.CyclomaticComplexMethod"}:
                match = re.search(r"(?:too long \(|complexity: )(\d+)\)", message)
                if match:
                    score = int(match[1])
                    message = message[:match.start(1)] + "{}" + message[match.end(1):]
            groups[path, rule, message].append(score)
    return groups


def regressions(current, base):
    for key, scores in current.items():
        previous = sorted(base.get(key, ()), reverse=True)
        for index, score in enumerate(sorted(scores, reverse=True)):
            if index >= len(previous) or score > previous[index]:
                path, rule, message = key
                yield f"{path} {rule} {message.replace('{}', str(score))}"


def main():
    root = Path.cwd()
    errors = list(ET.parse(root / "ktlint.xml").iter("error"))
    current = findings(root)
    print(f"ktlint: {len(errors)} findings")
    print(f"detekt: {sum(map(len, current.values()))} findings")
    failed = bool(errors)
    if os.environ["GITHUB_EVENT_NAME"] == "pull_request":
        base = findings(Path(os.environ["RUNNER_TEMP"]) / "base")
        for finding in regressions(current, base):
            print(finding)
            failed = True
    return int(failed)


if __name__ == "__main__":
    raise SystemExit(main())

"""Verify deployed semantic results and print the Commerce keyword baseline. Python 3, stdlib."""
import argparse
import json
import urllib.parse
import urllib.request

CASES = (
    ("wireless listening for commuting", {"PRD-001"}),
    ("gift for someone who runs", {"PRD-004", "PRD-008"}),
    ("morning coffee ritual", {"PRD-005"}),
)


def fetch(url, body=None):
    req = urllib.request.Request(
        url,
        data=json.dumps(body).encode() if body is not None else None,
        headers={"Accept": "application/json", "Content-Type": "application/json"},
    )
    with urllib.request.urlopen(req, timeout=15) as response:
        return json.load(response)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--discovery", default="http://localhost:18082")
    parser.add_argument("--commerce", default="http://localhost:18081")
    args = parser.parse_args()
    failed = []
    for query, expected in CASES:
        semantic = fetch(args.discovery.rstrip("/") + "/search/semantic", {"query": query, "limit": 3})
        params = urllib.parse.urlencode({"page": 0, "size": 3, "category": "", "q": query})
        keyword = fetch(args.commerce.rstrip("/") + "/products?" + params)
        semantic_ids = [r["productId"] for r in semantic["results"]]
        keyword_ids = [p["id"] for p in keyword["content"]]
        ok = (semantic["query"] == query and semantic["searchMode"] == "SEMANTIC"
              and len(semantic_ids) == 3 and bool(expected.intersection(semantic_ids)))
        print(f"{'PASS' if ok else 'FAIL'} {query!r}: {semantic['searchMode']}={semantic_ids} commerce_keyword={keyword_ids}")
        if not ok:
            failed.append(query)
    raise SystemExit(1 if failed else 0)


if __name__ == "__main__":
    main()

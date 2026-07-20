import { expect, test } from "@playwright/test";
import { MAX_ENV_ROWS, parseEnvText, rowsToRecord } from "../src/features/jobs/envFile";

test("env parser supports CRLF, comments, blanks, and quotes", () => {
  const rows = parseEnvText("# local\r\nMODE=\"research\"\r\n\r\nLABEL='alpha beta'\r\nMULTI=one\\ntwo");
  expect(rowsToRecord(rows, "Environment")).toEqual({ MODE: "research", LABEL: "alpha beta", MULTI: "one\\ntwo" });
});

test("env parser rejects duplicate keys and row overflow", () => {
  expect(() => parseEnvText("MODE=a\nMODE=b")).toThrow(/Duplicate environment key/);
  expect(() => parseEnvText(Array.from({ length: MAX_ENV_ROWS + 1 }, (_, index) => `KEY_${index}=value`).join("\n"))).toThrow(/limited/);
});

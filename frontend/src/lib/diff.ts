export interface DiffLine {
  type: 'context' | 'added' | 'removed';
  oldLine: number | null;
  newLine: number | null;
  text: string;
}

/** Lightweight LCS line diff shared by Safer SQL previews and Migration History comparisons. */
export function computeLineDiff(oldText: string, newText: string): DiffLine[] {
  const a = oldText.replace(/\r\n/g, '\n').split('\n');
  const b = newText.replace(/\r\n/g, '\n').split('\n');
  const n = a.length;
  const m = b.length;

  // Guard against extreme files in client render
  if (n * m > 250_000) {
    const out: DiffLine[] = [];
    a.forEach((line, i) => out.push({ type: 'removed', oldLine: i + 1, newLine: null, text: line }));
    b.forEach((line, i) => out.push({ type: 'added', oldLine: null, newLine: i + 1, text: line }));
    return out;
  }

  const dp: Int32Array[] = Array.from({ length: n + 1 }, () => new Int32Array(m + 1));
  for (let i = n - 1; i >= 0; i--) {
    for (let j = m - 1; j >= 0; j--) {
      if (a[i] === b[j]) {
        dp[i][j] = dp[i + 1][j + 1] + 1;
      } else {
        dp[i][j] = Math.max(dp[i + 1][j], dp[i][j + 1]);
      }
    }
  }

  const out: DiffLine[] = [];
  let i = 0;
  let j = 0;
  while (i < n && j < m) {
    if (a[i] === b[j]) {
      out.push({ type: 'context', oldLine: i + 1, newLine: j + 1, text: a[i] });
      i++;
      j++;
    } else if (dp[i + 1][j] >= dp[i][j + 1]) {
      out.push({ type: 'removed', oldLine: i + 1, newLine: null, text: a[i] });
      i++;
    } else {
      out.push({ type: 'added', oldLine: null, newLine: j + 1, text: b[j] });
      j++;
    }
  }
  while (i < n) {
    out.push({ type: 'removed', oldLine: i + 1, newLine: null, text: a[i] });
    i++;
  }
  while (j < m) {
    out.push({ type: 'added', oldLine: null, newLine: j + 1, text: b[j] });
    j++;
  }
  return out;
}

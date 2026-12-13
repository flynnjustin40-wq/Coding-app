package com.example.data

import com.example.compiler.CodeLanguage

data class StarterTemplate(
    val title: String,
    val fileName: String,
    val folderName: String,
    val language: CodeLanguage,
    val description: String,
    val code: String,
    val stdin: String = "",
)

object StarterTemplates {
    val all: List<StarterTemplate> = listOf(
        StarterTemplate(
            title = "Fibonacci & Prime Analyzer",
            fileName = "fibonacci_primes.py",
            folderName = "Python Labs",
            language = CodeLanguage.PYTHON,
            description = "List comprehensions, recursion, and formatted statistics in Python",
            code = """
# On-Device Python 3 Runtime
def fib(n):
    a, b = 0, 1
    seq = []
    for _ in range(n):
        seq.append(a)
        a, b = b, a + b
    return seq

def is_prime(num):
    if num < 2:
        return False
    d = 2
    while d * d <= num:
        if num % d == 0:
            return False
        d += 1
    return True

nums = fib(14)
primes = [x for x in nums if is_prime(x)]
print("Fibonacci (14):", nums)
print("Prime Fibonacci:", primes)
print(f"Sum={sum(nums)} | Max={max(nums)} | Primes={len(primes)}")
            """.trimIndent(),
        ),
        StarterTemplate(
            title = "C++17 Vector Sort & Stats",
            fileName = "vector_stats.cpp",
            folderName = "C++ Algorithms",
            language = CodeLanguage.CPP,
            description = "std::vector, std::sort, range-for loops, and std::cout streaming",
            code = """
#include <iostream>
#include <vector>
#include <algorithm>
#include <cmath>
using namespace std;

int factorial(int n) {
    if (n <= 1) return 1;
    return n * factorial(n - 1);
}

int main() {
    vector<int> scores = {42, 17, 93, 64, 28, 81};
    sort(scores.begin(), scores.end());

    cout << "Sorted scores: ";
    int sum = 0;
    for (auto s : scores) {
        cout << s << " ";
        sum += s;
    }
    cout << endl;

    double avg = (sum * 1.0) / scores.size();
    cout << "Average: " << avg << endl;
    cout << "6! = " << factorial(6) << endl;
    return 0;
}
            """.trimIndent(),
        ),
        StarterTemplate(
            title = "ES6 Pipeline & JSON",
            fileName = "analytics_pipeline.js",
            folderName = "JavaScript Studio",
            language = CodeLanguage.JAVASCRIPT,
            description = "Modern ES6 arrow functions, map/filter/reduce, and JSON formatting",
            code = """
// On-Device V8 JavaScript Engine
const tasks = [
  { name: "Lexer", ms: 1.4, done: true },
  { name: "Parser", ms: 2.8, done: true },
  { name: "Optimizer", ms: 4.1, done: false },
  { name: "CodeGen", ms: 1.9, done: true }
];

const completed = tasks.filter(t => t.done);
const totalMs = completed.reduce((acc, t) => acc + t.ms, 0);

console.log("Completed stages:", completed.map(t => t.name).join(" -> "));
console.log("Total compile time:", totalMs.toFixed(2) + " ms");
console.log("Summary JSON:", JSON.stringify({ count: completed.length, totalMs }));
            """.trimIndent(),
        ),
        StarterTemplate(
            title = "Quicksort Bytecode VM",
            fileName = "quicksort.fs",
            folderName = "Bytecode & SQL",
            language = CodeLanguage.FORGESCRIPT,
            description = "Compiles to stack VM bytecode — inspect real opcodes in the Compiler tab",
            code = """
// ForgeScript compiles to real Stack VM Bytecode!
// Open the 'Compiler' tab after running to inspect disassembly.
fn quicksort(arr, lo, hi) {
    if (lo >= hi) return;
    let pivot = arr[hi];
    let i = lo;
    for (let j = lo; j < hi; j += 1) {
        if (arr[j] < pivot) {
            let tmp = arr[i];
            arr[i] = arr[j];
            arr[j] = tmp;
            i += 1;
        }
    }
    let tmp = arr[i];
    arr[i] = arr[hi];
    arr[hi] = tmp;

    quicksort(arr, lo, i - 1);
    quicksort(arr, i + 1, hi);
}

let data = [34, 7, 23, 32, 5, 62, 14];
println("Before:", data.join(", "));
quicksort(data, 0, data.length - 1);
println("Sorted:", data.join(", "));
            """.trimIndent(),
        ),
        StarterTemplate(
            title = "SQLite Analytics Query",
            fileName = "sales_report.sql",
            folderName = "Bytecode & SQL",
            language = CodeLanguage.SQL,
            description = "In-memory SQLite tables, joins, GROUP BY aggregations, and tabular output",
            code = """
CREATE TABLE projects (
    id INTEGER PRIMARY KEY,
    name TEXT NOT NULL,
    language TEXT NOT NULL,
    stars INTEGER NOT NULL
);

INSERT INTO projects VALUES
  (1, 'CodeForge VM', 'C++', 1420),
  (2, 'PyTensor Lite', 'Python', 2890),
  (3, 'V8 Sandbox', 'JavaScript', 1950),
  (4, 'FastAST', 'C++', 1120),
  (5, 'DataPulse', 'Python', 1640);

SELECT
    language,
    COUNT(*) AS repos,
    SUM(stars) AS total_stars,
    ROUND(AVG(stars), 1) AS avg_stars
FROM projects
GROUP BY language
ORDER BY total_stars DESC;
            """.trimIndent(),
        ),
        StarterTemplate(
            title = "Interactive Stdin Calculator (C++)",
            fileName = "stdin_calc.cpp",
            folderName = "C++ Algorithms",
            language = CodeLanguage.CPP,
            description = "Reads numbers from the Stdin tab via std::cin >> a >> b",
            code = """
#include <iostream>
using namespace std;

int main() {
    int a, b;
    cin >> a >> b;
    cout << "Inputs: a=" << a << ", b=" << b << endl;
    cout << "Sum     = " << (a + b) << endl;
    cout << "Product = " << (a * b) << endl;
    cout << "GCD     = ";
    int x = a, y = b;
    while (y != 0) {
        int t = x % y;
        x = y;
        y = t;
    }
    cout << x << endl;
    return 0;
}
            """.trimIndent(),
            stdin = "48 18",
        ),
        StarterTemplate(
            title = "Word Frequency Counter (Python)",
            fileName = "word_freq.py",
            folderName = "Python Labs",
            language = CodeLanguage.PYTHON,
            description = "Dictionaries, sorting with lambdas, and string methods",
            code = """
text = "code compile run code debug ship compile code run"
counts = {}
for word in text.split():
    counts[word] = counts.get(word, 0) + 1

ranked = sorted(counts.items(), key=lambda pair: pair[1], reverse=True)
print("Word Frequency Leaderboard:")
for rank, item in enumerate(ranked, 1):
    w, c = item
    bar = "#" * c
    print(f"  {rank}. {w} -> {c} {bar}")
            """.trimIndent(),
        ),
    )

    fun boilerplateFor(language: CodeLanguage, title: String): String = when (language) {
        CodeLanguage.PYTHON -> """
# $title
def main():
    print("Hello from Python on device!")

main()
        """.trimIndent()
        CodeLanguage.JAVASCRIPT -> """
// $title
const greeting = "Hello from JavaScript V8 on device!";
console.log(greeting);
        """.trimIndent()
        CodeLanguage.CPP -> """
#include <iostream>
using namespace std;

// $title
int main() {
    cout << "Hello from C++17 on device!" << endl;
    return 0;
}
        """.trimIndent()
        CodeLanguage.FORGESCRIPT -> """
// $title
let msg = "Hello from ForgeScript Bytecode VM!";
println(msg);
        """.trimIndent()
        CodeLanguage.SQL -> """
-- $title
CREATE TABLE items (id INTEGER PRIMARY KEY, label TEXT);
INSERT INTO items VALUES (1, 'Hello SQLite'), (2, 'On-Device SQL');
SELECT * FROM items;
        """.trimIndent()
    }
}

package com.example

import com.example.compiler.CppEngine
import com.example.compiler.ForgeScriptEngine
import com.example.compiler.PythonEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CompilerEngineUnitTest {

    @Test
    fun pythonEngine_executesFunctionsComprehensionsAndFStrings() {
        val code = """
            def fib(n):
                a, b = 0, 1
                out = []
                for _ in range(n):
                    out.append(a)
                    a, b = b, a + b
                return out

            seq = fib(7)
            evens = [x for x in seq if x % 2 == 0]
            print(f"seq={seq} evens={evens}")
        """.trimIndent()

        val result = PythonEngine.execute(code, "")
        assertTrue("Expected Python success, stderr=${result.stderr}", result.success)
        assertEquals("seq=[0, 1, 1, 2, 3, 5, 8] evens=[0, 2, 8]", result.stdout)
    }

    @Test
    fun cppEngine_executesMainVectorSortAndCinCout() {
        val code = """
            #include <iostream>
            #include <vector>
            #include <algorithm>
            using namespace std;

            int add(int a, int b) {
                return a + b;
            }

            int main() {
                int x, y;
                cin >> x >> y;
                vector<int> v = {9, 3, 7, 1};
                sort(v.begin(), v.end());
                cout << "sum=" << add(x, y) << " min=" << v[0] << " max=" << v[3] << endl;
                return 0;
            }
        """.trimIndent()

        val result = CppEngine.execute(code, "15 27")
        assertTrue("Expected C++ success, stderr=${result.stderr}", result.success)
        assertEquals("sum=42 min=1 max=9", result.stdout)
        assertEquals("0", result.returnValue)
    }

    @Test
    fun forgeScriptEngine_compilesBytecodeAndRunsQuicksort() {
        val code = """
            fn fact(n) {
                if (n <= 1) return 1;
                return n * fact(n - 1);
            }
            let arr = [3, 1, 2];
            arr.push(fact(5));
            println(arr.join("-"));
        """.trimIndent()

        val result = ForgeScriptEngine.execute(code, "")
        assertTrue("Expected ForgeScript success, stderr=${result.stderr}", result.success)
        assertEquals("3-1-2-120", result.stdout.trim())
        assertTrue("Expected bytecode disassembly", result.inspection.bytecodeDisassembly.isNotEmpty())
        assertTrue("Expected positive VM instruction count", result.inspection.instructionCount > 0)
    }

    @Test
    fun infiniteLoopGuard_terminatesSafely() {
        val code = "while (true) { let x = 1; }"
        val result = ForgeScriptEngine.execute(code, "")
        assertFalse(result.success)
        assertTrue(result.stderr.contains("exceeded", ignoreCase = true))
    }
}

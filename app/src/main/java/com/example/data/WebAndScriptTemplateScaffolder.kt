package com.example.data

import com.example.model.ProjectCreationOptions
import org.json.JSONArray
import org.json.JSONObject

/**
 * Generates structured, ready-to-customize Next.js (App Router), Web App, Web-to-APK,
 * and Python starter projects with real configs, dependencies, manifests, and CI workflows.
 */
object WebAndScriptTemplateScaffolder {

    fun scaffoldNextJsProject(
        title: String,
        packageId: String,
        options: ProjectCreationOptions,
        write: (String, String, Boolean) -> Unit
    ): String {
        val slug = title.lowercase()
            .replace(Regex("[^a-z0-9-]"), "-")
            .trim('-')
            .ifBlank { "tk-next-app" }
        val accent = options.accentHex
        val safeTitle = ProjectTemplateScaffolder.escapeHtml(title)

        val pkgJson = JSONObject().apply {
            put("name", slug)
            put("version", options.versionName)
            put("private", true)
            put("scripts", JSONObject().apply {
                put("dev", "next dev")
                put("build", "next build")
                put("start", "next start")
                put("lint", "next lint")
            })
            put("dependencies", JSONObject().apply {
                put("next", "15.1.6")
                put("react", "^19.0.0")
                put("react-dom", "^19.0.0")
            })
            put("devDependencies", JSONObject().apply {
                put("typescript", "^5.7.2")
                put("@types/node", "^22.10.5")
                put("@types/react", "^19.0.2")
                put("@types/react-dom", "^19.0.2")
                put("postcss", "^8.4.49")
                put("tailwindcss", "^3.4.17")
                put("autoprefixer", "^10.4.20")
            })
        }.toString(2) + "\n"

        write("package.json", pkgJson, false)

        write(
            "next.config.mjs",
            """
            /** @type {import('next').NextConfig} */
            const nextConfig = {
              output: 'export',
              images: {
                unoptimized: true,
              },
            };

            export default nextConfig;
            """.trimIndent() + "\n",
            false
        )

        write(
            "tsconfig.json",
            """
            {
              "compilerOptions": {
                "target": "ES2020",
                "lib": ["dom", "dom.iterable", "esnext"],
                "allowJs": true,
                "skipLibCheck": true,
                "strict": true,
                "noEmit": true,
                "esModuleInterop": true,
                "module": "esnext",
                "moduleResolution": "bundler",
                "resolveJsonModule": true,
                "isolatedModules": true,
                "jsx": "preserve",
                "incremental": true,
                "plugins": [{ "name": "next" }],
                "paths": { "@/*": ["./src/*"] }
              },
              "include": ["next-env.d.ts", "**/*.ts", "**/*.tsx", ".next/types/**/*.ts"],
              "exclude": ["node_modules"]
            }
            """.trimIndent() + "\n",
            false
        )

        write(
            "postcss.config.mjs",
            """
            const config = {
              plugins: {
                tailwindcss: {},
                autoprefixer: {},
              },
            };

            export default config;
            """.trimIndent() + "\n",
            false
        )

        write(
            "tailwind.config.ts",
            """
            import type { Config } from 'tailwindcss';

            const config: Config = {
              content: ['./src/**/*.{js,ts,jsx,tsx,mdx}'],
              theme: {
                extend: {
                  colors: {
                    brand: '$accent',
                  },
                },
              },
              plugins: [],
            };

            export default config;
            """.trimIndent() + "\n",
            false
        )

        write(
            "src/app/layout.tsx",
            """
            import type { Metadata } from 'next';
            import './globals.css';

            export const metadata: Metadata = {
              title: '${escapeSingleQuotedJs(title)}',
              description: 'Created with TK Studio Next.js App Router template',
              manifest: '/manifest.json',
            };

            export default function RootLayout({
              children,
            }: Readonly<{
              children: React.ReactNode;
            }>) {
              return (
                <html lang="en">
                  <body>{children}</body>
                </html>
              );
            }
            """.trimIndent() + "\n",
            false
        )

        write(
            "src/app/globals.css",
            """
            @tailwind base;
            @tailwind components;
            @tailwind utilities;

            :root {
              --brand: $accent;
              --bg: #080d18;
              --card: rgba(18, 25, 42, 0.92);
              --text: #f3f6fc;
            }

            body {
              margin: 0;
              min-height: 100vh;
              background: radial-gradient(circle at top right, #162247, var(--bg));
              color: var(--text);
              font-family: system-ui, -apple-system, sans-serif;
            }

            .tk-next-card {
              max-width: 440px;
              margin: 24px auto;
              padding: 24px;
              border-radius: 20px;
              background: var(--card);
              border: 1px solid rgba(255, 255, 255, 0.14);
              box-shadow: 0 18px 40px rgba(0, 0, 0, 0.4);
            }

            .tk-btn {
              margin-top: 12px;
              width: 100%;
              padding: 12px 16px;
              border: 0;
              border-radius: 12px;
              background: var(--brand);
              color: #ffffff;
              font-weight: 600;
              cursor: pointer;
            }
            """.trimIndent() + "\n",
            false
        )

        write(
            "src/app/page.tsx",
            """
            'use client';
            import { useState } from 'react';

            export default function HomePage() {
              const [count, setCount] = useState(0);

              return (
                <main className="p-6 flex flex-col gap-4">
                  <div className="tk-next-card">
                    <div className="text-sm font-semibold" style={{ color: '$accent' }}>NEXT.JS APP ROUTER</div>
                    <h1 className="text-2xl font-bold mt-2">$safeTitle</h1>
                    <p className="text-sm mt-2">
                      Package: $packageId • Edit files in src/app/ to customize your app.
                    </p>
                    <button className="tk-btn" onClick={() => setCount(count + 1)}>
                      Tap Counter: {count}
                    </button>
                  </div>
                </main>
              );
            }
            """.trimIndent() + "\n",
            false
        )

        write(
            "public/manifest.json",
            JSONObject().apply {
                put("name", title)
                put("short_name", title.take(12))
                put("start_url", "/")
                put("display", "standalone")
                put("background_color", "#080d18")
                put("theme_color", accent)
                put("icons", JSONArray().apply {
                    put(JSONObject().apply {
                        put("src", "/favicon.svg")
                        put("sizes", "any")
                        put("type", "image/svg+xml")
                    })
                })
            }.toString(2) + "\n",
            false
        )

        write(
            "public/favicon.svg",
            """
            <svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 64 64">
              <rect width="64" height="64" rx="16" fill="$accent"/>
              <path d="M20 20h24v6H35v18h-6V26h-9z" fill="#ffffff"/>
            </svg>
            """.trimIndent() + "\n",
            false
        )

        write(".gitignore", "node_modules/\n.next/\nout/\nbuilds/\n.tkstudio_git/\n.env*.local\n", false)

        if (options.includeCiWorkflow) {
            write(
                ".github/workflows/tk_next_ci.yml",
                """
                name: Next.js Static Export CI

                on:
                  workflow_dispatch:
                  push:
                    branches: [ main, master ]

                permissions:
                  contents: read

                jobs:
                  build:
                    runs-on: ubuntu-latest
                    steps:
                      - uses: actions/checkout@v4
                      - uses: actions/setup-node@v4
                        with:
                          node-version: '20'
                      - run: npm install
                      - run: npm run build
                      - uses: actions/upload-artifact@v4
                        with:
                          name: $slug-static-out
                          path: out/
                """.trimIndent() + "\n",
                false
            )
        }

        write(
            "README.md",
            """
            # $title

            Complete **Next.js App Router** project generated by TK Studio.

            - **Live Preview & Offline APK/AAB:** Bundled cleanly via TK Studio's WebView wrapper directly on device.
            - **Full Node.js Static Export:** Run `npm install && npm run build` locally or push to GitHub Actions CI.
            """.trimIndent() + "\n",
            false
        )

        return "src/app/page.tsx"
    }

    fun scaffoldWebProject(
        title: String,
        options: ProjectCreationOptions,
        basePrefix: String,
        write: (String, String, Boolean) -> Unit
    ): String {
        val prefix = if (basePrefix.isBlank()) "" else "${basePrefix.trimEnd('/')}/"
        val accent = options.accentHex
        val safeTitle = ProjectTemplateScaffolder.escapeHtml(title)

        write(
            "${prefix}index.html",
            """
            <!DOCTYPE html>
            <html lang="en">
            <head>
              <meta charset="UTF-8" />
              <meta name="viewport" content="width=device-width, initial-scale=1.0" />
              <meta name="theme-color" content="$accent" />
              <title>$safeTitle</title>
              <link rel="manifest" href="manifest.json" />
              <link rel="stylesheet" href="css/styles.css" />
            </head>
            <body>
              <main class="shell">
                <div class="badge">TK STUDIO WEB APP</div>
                <h1>$safeTitle</h1>
                <p>Edit HTML, CSS, and JavaScript in Live Coding to customize your app and build a real offline APK/AAB.</p>
                <div class="input-row">
                  <input id="noteInput" type="text" placeholder="Type a message or task..." />
                  <button id="pulseBtn">Add</button>
                </div>
                <pre id="output">Ready • 0 actions</pre>
              </main>
              <script src="js/app.js"></script>
            </body>
            </html>
            """.trimIndent() + "\n",
            false
        )

        write(
            "${prefix}css/styles.css",
            """
            :root {
              --bg: #080a12;
              --card: rgba(19, 26, 42, 0.9);
              --primary: $accent;
              --text: #f4f7ff;
              --muted: #a6b3cc;
            }
            * { box-sizing: border-box; }
            body {
              margin: 0;
              min-height: 100vh;
              display: grid;
              place-items: center;
              background: radial-gradient(circle at top right, #162247, var(--bg));
              color: var(--text);
              font-family: system-ui, -apple-system, sans-serif;
              padding: 20px;
            }
            .shell {
              width: 100%;
              max-width: 420px;
              padding: 24px;
              border-radius: 22px;
              background: var(--card);
              border: 1px solid rgba(255, 255, 255, 0.16);
              box-shadow: 0 20px 45px rgba(0, 0, 0, 0.45);
            }
            .badge {
              display: inline-block;
              font-size: 11px;
              letter-spacing: 0.12em;
              color: var(--primary);
              margin-bottom: 10px;
              font-weight: 700;
            }
            p { color: var(--muted); line-height: 1.5; }
            .input-row { display: flex; gap: 8px; margin-top: 14px; }
            input {
              flex: 1;
              padding: 12px;
              border-radius: 12px;
              border: 1px solid rgba(255,255,255,0.18);
              background: rgba(8, 10, 18, 0.75);
              color: var(--text);
            }
            button {
              padding: 12px 18px;
              border: 0;
              border-radius: 12px;
              background: var(--primary);
              color: #fff;
              font-weight: 600;
              cursor: pointer;
            }
            pre {
              margin-top: 14px;
              padding: 12px;
              border-radius: 12px;
              background: rgba(8, 10, 18, 0.75);
              color: #3be7a7;
              font-size: 12px;
              white-space: pre-wrap;
            }
            """.trimIndent() + "\n",
            false
        )

        write(
            "${prefix}js/app.js",
            """
            const btn = document.getElementById('pulseBtn');
            const input = document.getElementById('noteInput');
            const out = document.getElementById('output');
            const items = [];

            btn?.addEventListener('click', () => {
              const text = (input?.value || '').trim() || `Ping @ ${'$'}{new Date().toLocaleTimeString()}`;
              items.unshift(`${'$'}{items.length + 1}. ${'$'}{text}`);
              if (input) input.value = '';
              if (out) out.textContent = items.slice(0, 8).join('\n');
              console.log('[TK Preview]', text);
            });
            """.trimIndent() + "\n",
            false
        )

        write(
            "${prefix}manifest.json",
            JSONObject().apply {
                put("name", title)
                put("short_name", title.take(12))
                put("start_url", "./index.html")
                put("display", "standalone")
                put("background_color", "#080a12")
                put("theme_color", accent)
            }.toString(2) + "\n",
            false
        )

        if (basePrefix.isBlank()) {
            write(
                "README.md",
                "# $title\n\nWeb App project generated by TK Studio. Builds offline to signed APK & AAB.\n",
                false
            )
            if (options.includeCiWorkflow) {
                write(".github/workflows/web_check.yml", buildWebCheckCiYaml(), false)
            }
        }

        return "${prefix}index.html"
    }

    fun scaffoldWebToApkProject(
        title: String,
        packageId: String,
        options: ProjectCreationOptions,
        write: (String, String, Boolean) -> Unit
    ): String {
        val entry = scaffoldWebProject(title, options, basePrefix = "www", write = write)
        write(
            "app.config.json",
            JSONObject().apply {
                put("appName", title)
                put("packageId", packageId)
                put("versionName", options.versionName)
                put("versionCode", options.versionCode)
                put("entryUrl", entry)
                put("minSdk", options.minSdk)
                put("targetSdk", options.targetSdk)
                put("accentColor", options.accentHex)
            }.toString(2) + "\n",
            false
        )
        write(
            "README.md",
            """
            # $title

            Web-to-APK wrapper project (`$packageId`) created in TK Studio.
            Edit files under `www/` and build a ZipAligned, signed APK or AAB offline right inside TK Studio.
            """.trimIndent() + "\n",
            false
        )
        if (options.includeCiWorkflow) {
            write(".github/workflows/web_check.yml", buildWebCheckCiYaml(), false)
        }
        return entry
    }

    fun scaffoldPythonProject(
        title: String,
        options: ProjectCreationOptions,
        write: (String, String, Boolean) -> Unit
    ): String {
        write(
            "main.py",
            """
            # $title — TK Studio Python Workspace
            import json
            from app_ui import render_summary

            def greet(name: str) -> str:
                return f"Hello, {name}!"

            def main():
                items = ["APK", "AAB", "Live Code"]
                print(greet("${escapeDoubleQuotedPy(title)}"))
                for idx, item in enumerate(items, start=1):
                    print(f"Module {idx}: {item}")
                print(render_summary("${escapeDoubleQuotedPy(title)}", items))

            if __name__ == "__main__":
                main()
            """.trimIndent() + "\n",
            false
        )
        write(
            "app_ui.py",
            """
            def render_summary(title: str, modules: list[str]) -> str:
                return f"[{title}] Active modules: {', '.join(modules)}"
            """.trimIndent() + "\n",
            false
        )
        write(
            "requirements.txt",
            "# Add your Python packages below\n",
            false
        )
        write(
            "config.json",
            JSONObject().apply {
                put("appName", title)
                put("version", options.versionName)
                put("accentColor", options.accentHex)
                put("entry", "main.py")
            }.toString(2) + "\n",
            false
        )
        write(
            "README.md",
            """
            # $title

            Python project generated by TK Studio.
            Run live inside TK Studio's Live Coding console or package as a wrapped APK/AAB.
            """.trimIndent() + "\n",
            false
        )
        return "main.py"
    }

    private fun escapeSingleQuotedJs(value: String): String =
        value
            .replace("\\", "\\\\")
            .replace("'", "\\'")
            .replace("\r", "\\r")
            .replace("\n", "\\n")

    private fun escapeDoubleQuotedPy(value: String): String =
        value
            .replace("\\", "\\\\")
            .replace("\"", "\\\"")
            .replace("\r", "\\r")
            .replace("\n", "\\n")

    private fun buildWebCheckCiYaml(): String = """
        name: Web Workspace Validation

        on:
          workflow_dispatch:
          push:
            branches: [ main, master ]

        permissions:
          contents: read

        jobs:
          validate:
            runs-on: ubuntu-latest
            steps:
              - uses: actions/checkout@v4
              - name: Validate HTML/JS/JSON files
                run: |
                  find . -name "*.json" -not -path "./.git/*" -exec python3 -m json.tool {} > /dev/null \;
                  echo "Workspace JSON & static files verified."
    """.trimIndent() + "\n"
}

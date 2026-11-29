// Bundles pev2-metrics.ts with dalibo/pev2's PlanService (TypeScript source,
// downloaded by the pev2-parity Maven profile) into one Node script.
import { build } from "esbuild"
import { existsSync } from "node:fs"
import path from "node:path"

const pev2Src = path.resolve(process.env.PEV2_SRC || "../pev2-src/pev2/src")
if (!existsSync(path.join(pev2Src, "services", "plan-service.ts"))) {
  console.error("pev2 source not found at " + pev2Src)
  process.exit(1)
}

// pev2 imports its own modules as "@/…"
const pev2Alias = {
  name: "pev2-alias",
  setup(b) {
    b.onResolve({ filter: /^@\// }, async (args) => {
      const result = await b.resolve("./" + args.path.slice(2), {
        kind: args.kind,
        resolveDir: pev2Src,
      })
      return result.errors.length ? { errors: result.errors } : { path: result.path }
    })
  },
}

await build({
  entryPoints: ["pev2-metrics.ts"],
  bundle: true,
  platform: "node",
  format: "cjs",
  target: "node18",
  outfile: "dist/pev2-metrics.cjs",
  plugins: [pev2Alias],
  nodePaths: [path.resolve("node_modules")],
  logLevel: "warning",
})

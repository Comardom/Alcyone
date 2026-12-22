module.exports = { apps: [{
  name: "alcyone",
  cwd: __dirname,
  script: "dist/index.js",
  interpreter: __dirname + "/runtime/node_modules/node/bin/node",
  node_args: "--env-file=/var/lib/alcyone/bridge.env",
  instances: 1,
  exec_mode: "fork",
  env: { DB_PATH: "/var/lib/alcyone/bridge.sqlite", PORT: "18761" }
}] };

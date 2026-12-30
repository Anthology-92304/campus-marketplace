const path = require("node:path");
module.exports = async function serveBundle(p,root){
// Serve the local H5 bundle at the demo origin. API calls use the running server.
    for (const url of [root, root + "assets/**"]) {
      await p.route(url, route => {
        const file = new URL(route.request().url()).pathname.slice(1) || "index.html";
        return route.fulfill({path: path.join("mini/dist/build/h5",file)});
      });
    }
};

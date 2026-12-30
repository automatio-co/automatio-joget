// Installs the plugin in a real Joget the way an administrator does, runs a process with it and reads the stored form.
// Usage: node e2e/run.mjs <plugin.jar> <app.jwa>
import assert from "node:assert/strict";
import { mkdirSync } from "node:fs";
import { createServer } from "node:http";
import { chromium } from "playwright";

const [jar, app] = process.argv.slice(2);
const base = "http://localhost:8080/jw/web";
const out = new URL("out/", import.meta.url).pathname;
mkdirSync(out, { recursive: true });

// A stand-in for the service, so that the test needs no key and costs nothing.
const seen = [];
const looks = {};
createServer(async (request, response) => {
	let text = "";
	for await (const chunk of request) text += chunk;
	const body = text ? JSON.parse(text) : undefined;
	seen.push({ call: `${request.method} ${request.url}`, body, key: request.headers.authorization });
	const send = (status, answer) => response.writeHead(status, { "content-type": "application/json" }).end(JSON.stringify(answer));
	if (request.headers.authorization !== "Bearer test-key") return send(401, {});
	if (request.url === "/agent") return send(202, { jobId: body.goal === "A long job" ? "task-2" : "task-1", status: "running" });
	if (request.url.startsWith("/agent/")) {
		const id = request.url.slice(7);
		looks[id] = (looks[id] ?? 0) + 1;
		if (id === "task-1" && looks[id] < 3) return send(200, { jobId: id, status: "running", result: null });
		return send(200, { jobId: id, status: "completed", result: id === "task-1" ? "Müller & Söhne makes \"pumps\".\nSecond line with #date.yyyy#." : "Done later.", creditsSpent: 42 });
	}
	if (request.url === "/tools/web_search") return send(200, { success: true, data: { results: [{ title: "Contact", url: "https://example.com/contact", description: "Head office" }] } });
	if (body.url.endsWith("gone")) return send(200, { success: false, error: "The page does not exist." });
	return send(200, { success: true, data: { title: "Example", content: "Page text. ".repeat(3000) } });
}).listen(9900, "0.0.0.0");

const until = Date.now() + 8 * 60_000;
for (;;) {
	const ready = await fetch(`${base}/login`).then((r) => r.ok, () => false);
	if (ready) break;
	assert(Date.now() < until, "Joget did not start");
	await new Promise((done) => setTimeout(done, 3000));
}

const browser = await chromium.launch({ channel: "chrome" });
const page = await browser.newPage({ viewport: { width: 1600, height: 1000 } });
const shot = (name) => page.screenshot({ path: `${out}${name}.png` });
try {
	await page.goto(`${base}/login`);
	await page.fill("#j_username", "admin");
	await page.fill("#j_password", "admin");
	await Promise.all([page.waitForURL((url) => !url.pathname.endsWith("/login")), page.press("#j_password", "Enter")]);

	for (const [form, file] of [["setting/plugin/upload", jar], ["app/import", app]]) {
		await page.goto(`${base}/console/${form}`);
		await page.setInputFiles("input[type=file]", file);
		await shot(form.replaceAll("/", "-"));
		await Promise.all([page.waitForNavigation({ timeout: 180_000 }), page.locator("form input[type=submit], form button[type=submit], .form-button").first().click()]);
		await page.waitForTimeout(4000);
		await shot(`${form.replaceAll("/", "-")}-done`);
	}

	const api = async (path, fields = {}) => {
		const response = await fetch(`${base}/json/${path}`, { method: "POST", headers: { referer: base }, body: new URLSearchParams({ j_username: "admin", j_password: "admin", ...fields }) });
		const text = await response.text();
		assert(response.ok, `${path}: ${response.status} ${text.slice(0, 300)}`);
		return text ? JSON.parse(text) : {};
	};
	await api("console/app/supplier_check/1/publish");
	const load = () => api("data/form/load/supplier_check/supplier/record-1");
	await api("data/form/store/supplier_check/supplier/record-1", { company: "Müller \"Pumpen\" & Söhne" });
	console.log("stored", (await load()).company);
	const started = await api("workflow/process/start/supplier_check:latest:check", { recordId: "record-1" });
	console.log("process", started);

	let record = await load();
	for (let i = 0; i < 60 && !record.later; i++) {
		await new Promise((done) => setTimeout(done, 1000));
		record = await load();
	}
	console.log(seen.map(({ call, body }) => `${call} ${JSON.stringify(body ?? "")}`).join("\n"));
	console.log({ ...record, page: record.page?.length });

	assert.equal(record.company, "Müller \"Pumpen\" & Söhne", "the other fields of the record stay");
	assert.equal(record.answer.replaceAll("\r", ""), "Müller & Söhne makes \"pumps\".\nSecond line with #date.yyyy#.");
	assert.equal(record.status, "completed");
	assert.equal(record.task_id, "task-1");
	assert.equal(record.credits, "42");
	assert.equal(JSON.parse(record.results)[0].url, "https://example.com/contact");
	assert.equal(record.page_title, "Example");
	assert.equal(record.page.length, 33_000);
	assert.equal(record.note, "The page does not exist.");
	assert.equal(record.later, "Done later.");
	const bodies = seen.filter((one) => one.body).map((one) => one.body);
	assert.equal(bodies[0].goal, "Find the official website of Müller \"Pumpen\" & Söhne and describe in two sentences what the company makes.");
	assert.equal(bodies[1].query, "Müller \"Pumpen\" & Söhne head office, task completed");
	assert.equal(seen.filter((one) => one.call === "POST /agent").length, 2, "every task is started once");

	console.log("all actions passed");

	// Pictures of the settings, for the listing.
	if (!process.env.PICTURES) process.exit(0);
	await page.goto(`${base}/console/app/supplier_check/1/process/builder`, { waitUntil: "load" });
	await page.waitForTimeout(6000);
	await page.getByText("Disable Hints").last().click({ force: true, timeout: 5000 }).catch((error) => console.log(error.message.slice(0, 300)));
	await page.waitForTimeout(1500);
	await shot("process");
	await page.locator(".node:visible, .process-node:visible, div:visible").getByText("Ask the Automatio agent", { exact: true }).first().click({ force: true });
	await page.waitForTimeout(3000);
	await page.getByText("Mapping", { exact: true }).last().click();
	await page.waitForTimeout(4000);
	await shot("settings");
	for (const [name, title] of [["form", "Store in a form"], ["variables", "Store in workflow variables"]]) {
		await page.getByText(title, { exact: true }).last().scrollIntoViewIfNeeded().catch((error) => console.log(error.message.slice(0, 200)));
		await page.waitForTimeout(1500);
		await shot(`settings-${name}`);
	}
} catch (error) {
	await shot("failure");
	console.error(await page.locator("body").innerText().then((text) => text.slice(0, 1500), () => ""));
	throw error;
} finally {
	await browser.close();
}
process.exit(0);

# Automatio Tool for Joget DX

A process tool for [Joget DX](https://www.joget.com) 8 and 9. A step of your process hands a task to an [Automatio](https://automatio.ai) agent. You write the task in plain words. The agent opens pages in a real browser, does research, writes and runs code, and brings back the finished result. The tool stores it in a form field or a workflow variable.

| Action | What it does |
| --- | --- |
| **Run a task and wait for the answer** | Hands a task to the agent and waits, 5 minutes unless you set another time (up to 60) |
| **Start a task and go on** | Hands over a task and stores its ID, so the process does not wait |
| **Get a task that was started** | Reads the status and the answer of a task by its ID |
| **Search the web** | Stores the results as text and as JSON |
| **Read a web page** | Stores the title and the main text of a public page |

## Install

1. Download `automatio-joget-1.0.0.jar` from the [releases](https://github.com/automatio-co/automatio-joget/releases).
2. In Joget open **Settings > Manage Plugins > Upload Plugin** and choose the file.
3. Create an API key at [automatio.ai/integrations](https://automatio.ai/integrations?tab=api-keys). Tick **Agent runs** for tasks, and then **Data tools** for search and page reading.
4. In your app open **Plugin Default Properties**, add **Automatio Tool** and enter the key. Every step of the app then uses it, and you leave the field empty in the steps.

A new Automatio account starts with 1,000 free credits, no card needed. Each call uses credits. Prices: [automatio.ai/pricing](https://automatio.ai/pricing).

## Use

1. Add a **Tool** to your process and map it to **Automatio Tool**.
2. Choose the action and describe the task. Hash variables work in every field:

   > Find the official website of #form.supplier.company# and describe in two sentences what the company makes.

3. Under **Store in a form** choose the form and say which value goes in which field. The other fields of the record stay as they are.
4. Under **Store in workflow variables** put **Status** in a variable, and let the process choose its next step by it.

| Value | Holds |
| --- | --- |
| Answer | The answer of the task, the search results as text, or the text of the page |
| Status | `completed`, `running`, `awaiting_input`, `failed` or `cancelled` |
| Error or note | Why it failed, or what to know about the answer |
| Task ID, Link to the task, Credits spent | For the task actions |
| Page title | For **Read a web page** |
| Search results as JSON | A list of `title`, `url` and `description` |

## Good to know

- A problem does not stop the process: **Status** is `failed` and **Error or note** says why. The same line is in the Joget log.
- While a step waits, the person who submitted the form waits too. For a long job use **Start a task and go on**, and read the answer in a later step with **Get a task that was started**.
- When the waiting time is over, **Status** is `running` and the task goes on in Automatio.
- When the agent has a question, **Status** is `awaiting_input`. Answer it with the link to the task.
- A task start is repeated after a network error without starting a second task. The other actions are not repeated after a server error, because the first call may have been paid.
- The answers are written by an AI and can be wrong or incomplete.

## Data

The tool sends what you enter (the task, the search, the address of the page) and your key to automatio.ai. It collects no usage data of its own. How Automatio handles data: [automatio.ai/privacy](https://automatio.ai/privacy).

## Build

The plugin compiles against the jars of your own Joget (9.1.4 here), so copy them into your local Maven repository first:

```bash
e2e/install-joget-jars.sh /opt/joget/apache-tomcat/webapps/jw/WEB-INF/lib
mvn package -Djoget.version=9.1.4
```

`e2e/` holds the test that GitHub runs: it installs the plugin in a real Joget 9.1.4 and 8.2.15, runs a process with every action and reads the stored form.

Help: support@automatio.ai or an [issue](https://github.com/automatio-co/automatio-joget/issues). MIT License.

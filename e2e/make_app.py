"""Writes a small Joget app with one form and one process of six Automatio steps: python3 e2e/make_app.py <file.jwa>"""
import json
import sys
import zipfile
from xml.sax.saxutils import escape

APP, FORM, TOOL = "supplier_check", "supplier", "ai.automatio.joget.AutomatioTool"
FIELDS = [("company", "Company", "TextField"), ("answer", "Answer", "TextArea"), ("status", "Status", "TextField"),
          ("task_id", "Task ID", "TextField"), ("credits", "Credits", "TextField"), ("results", "Search", "TextArea"),
          ("page_title", "Page title", "TextField"), ("page", "Page text", "TextArea"), ("note", "Note", "TextField"),
          ("later", "Task without waiting", "TextArea")]


def grid(key, **pairs):
    return [{key: name, "output": output} for name, output in pairs.items()]


def step(action, form, variables=(), **settings):
    return {"apiKey": "", "action": action, "goal": "", "waitMinutes": "5", "conversationId": "", "model": "", "taskId": "", "query": "",
            "country": "", "url": "", **settings, "formDefId": FORM, "formMapping": form, "storeRecordId": "", "variableMapping": list(variables)}


STEPS = [
    ("ask_agent", "Ask the Automatio agent", step(
        "runTask", grid("field", answer="answer", status="status", task_id="taskId", credits="creditsSpent"), grid("variable", agent_status="status"),
        goal="Find the official website of #form.supplier.company# and describe in two sentences what the company makes.")),
    ("search", "Search the web", step(
        "searchWeb", grid("field", results="results"), query="#form.supplier.company# head office, task #variable.agent_status#", country="DE")),
    ("read", "Read a page", step("readPage", grid("field", page_title="title", page="answer"), url="https://example.com/a")),
    ("wrong_page", "Read a page that is gone", step("readPage", grid("field", note="error"), url="https://example.com/gone")),
    ("start_only", "Start a task", step("startTask", [], grid("variable", agent_task="taskId"), goal="A long job")),
    ("get_later", "Get the task", step("getTask", grid("field", later="answer"), taskId="#variable.agent_task#")),
]


def element(kind, props, children=None):
    return {"className": "org.joget.apps.form." + kind, "properties": props, **({"elements": children} if children is not None else {})}


binder = {"className": "org.joget.apps.form.lib.WorkflowFormBinder", "properties": {}}
form = element("model.Form", {"id": FORM, "name": "Supplier", "tableName": FORM, "loadBinder": binder, "storeBinder": binder}, [
    element("model.Section", {"id": "section1", "label": "Supplier"}, [
        element("model.Column", {"width": "100%"}, [
            element("lib." + kind, {"id": name, "label": label, **({"rows": "5", "cols": "80"} if kind == "TextArea" else {})})
            for name, label, kind in FIELDS])])])


def attribute(name, value):
    return f'<ExtendedAttribute Name="{name}" Value="{value}"/>'


activities = "".join(
    f'<Activity Id="{name}" Name="{label}"><Implementation><Tool Id="default_application"/></Implementation><Performer>system</Performer>'
    f'<ExtendedAttributes>{attribute("JaWE_GRAPH_PARTICIPANT_ID", "system")}{attribute("JaWE_GRAPH_OFFSET", f"{120 + 190 * i},40")}</ExtendedAttributes></Activity>'
    for i, (name, label, _) in enumerate(STEPS))
line = "<ExtendedAttributes>" + attribute("JaWE_GRAPH_TRANSITION_STYLE", "NO_ROUTING_ORTHOGONAL") + "</ExtendedAttributes>"
transitions = "".join(f'<Transition From="{a[0]}" Id="t{i}" To="{b[0]}">{line}</Transition>' for i, (a, b) in enumerate(zip(STEPS, STEPS[1:])))
data = "".join(f'<DataField Id="{v}" IsArray="FALSE"><DataType><BasicType Type="STRING"/></DataType></DataField>' for v in ("agent_status", "agent_task"))
ends = [f"JaWE_GRAPH_PARTICIPANT_ID=system,CONNECTING_ACTIVITY_ID={name},X_OFFSET={x},Y_OFFSET=50,JaWE_GRAPH_TRANSITION_STYLE=NO_ROUTING_ORTHOGONAL,TYPE={kind}_DEFAULT"
        for name, x, kind in ((STEPS[0][0], 40, "START"), (STEPS[-1][0], 120 + 190 * len(STEPS), "END"))]
xpdl = f'''<?xml version="1.0" encoding="UTF-8" standalone="no"?>
<Package xmlns="http://www.wfmc.org/2002/XPDL1.0" xmlns:xpdl="http://www.wfmc.org/2002/XPDL1.0" xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance" Id="{APP}" Name="Supplier check" xsi:schemaLocation="http://www.wfmc.org/2002/XPDL1.0 http://wfmc.org/standards/docs/TC-1025_schema_10_xpdl.xsd">
<PackageHeader><XPDLVersion>1.0</XPDLVersion><Vendor/><Created/></PackageHeader><Script Type="text/javascript"/>
<Participants><Participant Id="system" Name="Automatio"><ParticipantType Type="SYSTEM"/></Participant></Participants>
<Applications><Application Id="default_application"/></Applications>
<WorkflowProcesses><WorkflowProcess Id="check" Name="Check a supplier"><ProcessHeader DurationUnit="h"/><DataFields>{data}</DataFields>
<Activities>{activities}</Activities><Transitions>{transitions}</Transitions>
<ExtendedAttributes>{attribute("JaWE_GRAPH_WORKFLOW_PARTICIPANT_ORDER", "system")}{attribute("JaWE_GRAPH_START_OF_WORKFLOW", ends[0])}{attribute("JaWE_GRAPH_END_OF_WORKFLOW", ends[1])}</ExtendedAttributes>
</WorkflowProcess></WorkflowProcesses>
<ExtendedAttributes>{attribute("EDITING_TOOL", "Web Workflow Designer")}{attribute("EDITING_TOOL_VERSION", "5.0-pre-alpha")}</ExtendedAttributes></Package>'''

dates = '<dateCreated class="java.sql.Timestamp">2026-12-01 09:00:00.0 UTC</dateCreated><dateModified class="java.sql.Timestamp">2026-12-01 09:00:00.0 UTC</dateModified>'
mapping = "".join(
    f"<entry><string>check::{name}</string><packageActivityPlugin><processDefId>check</processDefId><activityDefId>{name}</activityDefId>"
    f"<pluginName>{TOOL}</pluginName><pluginProperties>{escape(json.dumps(settings))}</pluginProperties></packageActivityPlugin></entry>"
    for name, _, settings in STEPS)
app = f'''<appDefinition><appId>{APP}</appId><id>{APP}</id><version>1</version><name>Supplier check</name>{dates}
<packageDefinitionList><packageDefinition><id>{APP}</id><version>1</version><name>Supplier check</name>{dates}
<packageActivityFormMap/><packageActivityPluginMap>{mapping}</packageActivityPluginMap>
<packageParticipantMap><entry><string>check::processStartWhiteList</string><packageParticipant><processDefId>check</processDefId><participantId>processStartWhiteList</participantId><type>role</type><value>loggedInUser</value></packageParticipant></entry></packageParticipantMap>
</packageDefinition></packageDefinitionList>
<formDefinitionList><formDefinition><id>{FORM}</id><appId>{APP}</appId><appVersion>1</appVersion><name>Supplier</name><tableName>{FORM}</tableName><json>{escape(json.dumps(form))}</json>{dates}</formDefinition></formDefinitionList>
<userviewDefinitionList/><datalistDefinitionList/>
<pluginDefaultPropertiesList><pluginDefaultProperties><id>{TOOL}</id><appId>{APP}</appId><appVersion>1</appVersion><pluginName>Automatio Tool</pluginName><pluginDescription></pluginDescription><pluginProperties>{escape(json.dumps({"apiKey": "test-key"}))}</pluginProperties></pluginDefaultProperties></pluginDefaultPropertiesList>
<environmentVariableList/><messageList/><createdBy>admin</createdBy></appDefinition>'''

with zipfile.ZipFile(sys.argv[1], "w", zipfile.ZIP_DEFLATED) as out:
    out.writestr("appDefinition.xml", app)
    out.writestr("package.xpdl", xpdl)

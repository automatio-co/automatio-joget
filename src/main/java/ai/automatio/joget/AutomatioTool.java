package ai.automatio.joget;

import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.UUID;
import org.joget.apps.app.model.AppDefinition;
import org.joget.apps.app.service.AppService;
import org.joget.apps.app.service.AppUtil;
import org.joget.apps.form.dao.FormDataDao;
import org.joget.apps.form.model.FormRow;
import org.joget.apps.form.model.FormRowSet;
import org.joget.commons.util.LogUtil;
import org.joget.plugin.base.DefaultApplicationPlugin;
import org.joget.workflow.model.WorkflowAssignment;
import org.joget.workflow.model.service.WorkflowManager;

/** Process tool: hands a task to an Automatio agent, searches the web or reads a web page, and stores the answer. */
public class AutomatioTool extends DefaultApplicationPlugin {

    static final String VERSION = "1.0.0";
    private static final String TAG = AutomatioTool.class.getName();

    @Override
    public String getName() {
        return "Automatio Tool";
    }

    @Override
    public String getLabel() {
        return "Automatio Tool";
    }

    @Override
    public String getVersion() {
        return VERSION;
    }

    @Override
    public String getDescription() {
        return "Hands a task to an Automatio agent, searches the web or reads a web page.";
    }

    @Override
    public String getClassName() {
        return AutomatioTool.class.getName();
    }

    @Override
    public String getPropertyOptions() {
        return AppUtil.readPluginResource(AutomatioTool.class.getName(), "/properties/automatioTool.json", null, true, null);
    }

    /** Never throws: the process goes on, and the outputs "status" and "error" tell it what happened. */
    @Override
    public Object execute(Map properties) {
        WorkflowAssignment assignment = (WorkflowAssignment) properties.get("workflowAssignment");
        String apiUrl = System.getProperty("automatio.apiUrl", "https://automatio.ai/api/v1");
        long lookEveryMs = Long.getLong("automatio.lookEveryMs", 5000);
        // One step of a process has one activity ID, so a step that Joget repeats does not start a second task.
        String idempotencyKey = "joget-" + (assignment == null ? UUID.randomUUID().toString()
                : UUID.nameUUIDFromBytes((assignment.getActivityId() + "\n" + text(properties, "goal")).getBytes(StandardCharsets.UTF_8)).toString());

        AutomatioClient client = new AutomatioClient(apiUrl, text(properties, "apiKey"), Math.min(2000, lookEveryMs));
        Map<String, String> output = new Action(client, name -> text(properties, name), lookEveryMs).run(idempotencyKey);
        if (!output.get("error").isEmpty()) {
            LogUtil.warn(TAG, "Automatio Tool: " + output.get("error"));
        }
        try {
            storeInForm(properties, assignment, output);
            storeInVariables(properties, assignment, output);
        } catch (Exception e) {
            LogUtil.error(TAG, e, "Automatio Tool: the answer could not be stored. Task ID: " + output.get("taskId"));
        }
        return output.get("answer");
    }

    private void storeInForm(Map properties, WorkflowAssignment assignment, Map<String, String> output) {
        String formDefId = text(properties, "formDefId");
        Object[] mapping = grid(properties, "formMapping");
        if (formDefId.isEmpty() || mapping.length == 0) {
            return;
        }
        AppService appService = (AppService) AppUtil.getApplicationContext().getBean("appService");
        String recordId = text(properties, "storeRecordId");
        if (recordId.isEmpty() && assignment != null) {
            recordId = appService.getOriginProcessId(assignment.getProcessId());
        }
        if (recordId.isEmpty() && properties.get("recordId") != null) {
            recordId = properties.get("recordId").toString();
        }
        if (recordId.isEmpty()) {
            LogUtil.warn(TAG, "Automatio Tool: there is no record to store the answer in. Set Record ID.");
            return;
        }
        AppDefinition app = properties.get("appDef") instanceof AppDefinition
                ? (AppDefinition) properties.get("appDef") : AppUtil.getCurrentAppDefinition();
        String table = appService.getFormTableName(app, formDefId);
        FormDataDao dao = (FormDataDao) AppUtil.getApplicationContext().getBean("formDataDao");
        FormRow row = dao.load(formDefId, table, recordId);
        if (row == null) {
            row = new FormRow();
            row.setId(recordId);
        }
        for (Object line : mapping) {
            String field = text((Map) line, "field");
            if (!field.isEmpty()) {
                row.setProperty(field, output.getOrDefault(text((Map) line, "output"), ""));
            }
        }
        FormRowSet rows = new FormRowSet();
        rows.add(row);
        dao.saveOrUpdate(formDefId, table, rows);
    }

    private void storeInVariables(Map properties, WorkflowAssignment assignment, Map<String, String> output) {
        if (assignment == null) {
            return;
        }
        WorkflowManager workflowManager = (WorkflowManager) AppUtil.getApplicationContext().getBean("workflowManager");
        for (Object line : grid(properties, "variableMapping")) {
            String variable = text((Map) line, "variable");
            if (!variable.isEmpty()) {
                workflowManager.activityVariable(assignment.getActivityId(), variable, output.getOrDefault(text((Map) line, "output"), ""));
            }
        }
    }

    private static Object[] grid(Map properties, String name) {
        Object value = properties.get(name);
        return value instanceof Object[] ? (Object[]) value : new Object[0];
    }

    private static String text(Map line, String key) {
        Object value = line.get(key);
        return value == null ? "" : value.toString().trim();
    }
}

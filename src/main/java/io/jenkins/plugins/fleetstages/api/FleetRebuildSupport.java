package io.jenkins.plugins.fleetstages.api;

import hudson.model.BooleanParameterDefinition;
import hudson.model.BooleanParameterValue;
import hudson.model.Cause;
import hudson.model.CauseAction;
import hudson.model.ChoiceParameterDefinition;
import hudson.model.ParameterDefinition;
import hudson.model.ParameterValue;
import hudson.model.ParametersAction;
import hudson.model.ParametersDefinitionProperty;
import hudson.model.PasswordParameterDefinition;
import hudson.model.PasswordParameterValue;
import hudson.model.StringParameterDefinition;
import hudson.model.StringParameterValue;
import hudson.model.TextParameterDefinition;
import hudson.model.TextParameterValue;
import hudson.model.queue.QueueTaskFuture;
import java.util.ArrayList;
import java.util.List;
import javax.servlet.http.HttpServletResponse;
import net.sf.json.JSONArray;
import net.sf.json.JSONObject;
import org.jenkinsci.plugins.workflow.job.WorkflowJob;
import org.jenkinsci.plugins.workflow.job.WorkflowRun;
import org.kohsuke.stapler.HttpResponse;

/**
 * Package-private helper for parameterized {@code rebuild-params} and {@code rebuild} (#15).
 */
final class FleetRebuildSupport {

    private FleetRebuildSupport() {
    }

    static boolean hasOverridableParameters(WorkflowJob job) {
        ParametersDefinitionProperty prop = job != null ? job.getProperty(ParametersDefinitionProperty.class) : null;
        if (prop == null) {
            return false;
        }
        for (ParameterDefinition def : prop.getParameterDefinitions()) {
            if (resolveParamType(def) != null) {
                return true;
            }
        }
        return false;
    }

    static HttpResponse getRebuildParamsResponse(WorkflowJob job, WorkflowRun run) {
        JSONObject out = new JSONObject();
        out.put("job", job.getFullName());
        out.put("build", run.getNumber());
        JSONArray paramsArr = new JSONArray();

        ParametersDefinitionProperty prop = job.getProperty(ParametersDefinitionProperty.class);
        ParametersAction prevAction = run.getAction(ParametersAction.class);
        if (prop != null) {
            for (ParameterDefinition def : prop.getParameterDefinitions()) {
                String type = resolveParamType(def);
                if (type == null) {
                    continue;
                }
                String name = def.getName();
                ParameterValue prev = prevAction != null ? prevAction.getParameter(name) : null;
                ParameterValue effective = prev != null ? prev : def.getDefaultParameterValue();

                JSONObject item = new JSONObject();
                item.put("name", name);
                item.put("type", type);
                item.put("description", def.getDescription() != null ? def.getDescription() : "");
                if ("password".equals(type)) {
                    // Never expose secret values back to the browser.
                    item.put("value", "");
                    item.put("hasPrevious", prev != null);
                } else if ("boolean".equals(type)) {
                    boolean boolVal = effective instanceof BooleanParameterValue
                            ? ((BooleanParameterValue) effective).value
                            : (effective != null && Boolean.parseBoolean(String.valueOf(effective.getValue())));
                    item.put("value", boolVal);
                } else {
                    item.put("value", effective != null && effective.getValue() != null
                            ? String.valueOf(effective.getValue()) : "");
                    if (def instanceof ChoiceParameterDefinition) {
                        JSONArray choices = new JSONArray();
                        choices.addAll(((ChoiceParameterDefinition) def).getChoices());
                        item.put("choices", choices);
                    }
                }
                paramsArr.add(item);
            }
        }
        out.put("params", paramsArr);
        return FleetPresetSupport.jsonResponse(HttpServletResponse.SC_OK, out.toString());
    }

    static HttpResponse rebuildWithParameters(WorkflowJob job, WorkflowRun run, String paramsJson) {
        JSONObject overrides;
        try {
            overrides = JSONObject.fromObject(paramsJson);
        } catch (RuntimeException ex) {
            return FleetPresetSupport.jsonError(HttpServletResponse.SC_BAD_REQUEST, "Invalid paramsJson payload");
        }

        ParametersDefinitionProperty prop = job.getProperty(ParametersDefinitionProperty.class);
        ParametersAction prevAction = run.getAction(ParametersAction.class);
        List<ParameterValue> values = new ArrayList<>();

        if (prop != null) {
            for (ParameterDefinition def : prop.getParameterDefinitions()) {
                String name = def.getName();
                ParameterValue prev = prevAction != null ? prevAction.getParameter(name) : null;
                ParameterValue fallback = prev != null ? prev : def.getDefaultParameterValue();
                if (!overrides.has(name)) {
                    if (fallback != null) values.add(fallback);
                    continue;
                }

                Object rawObj = overrides.get(name);
                if (def instanceof BooleanParameterDefinition) {
                    boolean b = rawObj instanceof Boolean
                            ? (Boolean) rawObj
                            : Boolean.parseBoolean(String.valueOf(rawObj));
                    values.add(new BooleanParameterValue(name, b));
                } else if (def instanceof ChoiceParameterDefinition) {
                    String val = rawObj != null ? String.valueOf(rawObj) : "";
                    List<String> allowed = ((ChoiceParameterDefinition) def).getChoices();
                    if (!allowed.contains(val)) {
                        return FleetPresetSupport.jsonError(
                                HttpServletResponse.SC_BAD_REQUEST,
                                "Invalid choice value for parameter: " + name);
                    }
                    values.add(new StringParameterValue(name, val));
                } else if (def instanceof TextParameterDefinition) {
                    values.add(new TextParameterValue(name, rawObj != null ? String.valueOf(rawObj) : ""));
                } else if (def instanceof StringParameterDefinition) {
                    values.add(new StringParameterValue(name, rawObj != null ? String.valueOf(rawObj) : ""));
                } else if (def instanceof PasswordParameterDefinition) {
                    String pwd = rawObj != null ? String.valueOf(rawObj) : "";
                    if (!pwd.isEmpty()) {
                        values.add(new PasswordParameterValue(name, pwd));
                    } else if (fallback != null) {
                        values.add(fallback);
                    }
                } else if (fallback != null) {
                    values.add(fallback);
                }
            }
        } else if (prevAction != null) {
            values.addAll(prevAction.getParameters());
        }

        QueueTaskFuture<WorkflowRun> future = job.scheduleBuild2(
                0,
                new ParametersAction(values),
                new CauseAction(new Cause.UserIdCause()));
        return FleetPresetSupport.okJson(future != null);
    }

    private static String resolveParamType(ParameterDefinition def) {
        if (def instanceof BooleanParameterDefinition) return "boolean";
        if (def instanceof ChoiceParameterDefinition) return "choice";
        if (def instanceof TextParameterDefinition) return "text";
        if (def instanceof PasswordParameterDefinition) return "password";
        if (def instanceof StringParameterDefinition) return "string";
        return null;
    }
}

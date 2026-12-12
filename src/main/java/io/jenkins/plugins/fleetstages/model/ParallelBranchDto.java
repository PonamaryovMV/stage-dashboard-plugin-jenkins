package io.jenkins.plugins.fleetstages.model;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import net.sf.json.JSONArray;
import net.sf.json.JSONNull;
import net.sf.json.JSONObject;

/**
 * DTO representing one parallel execution branch inside a parent pipeline stage.
 */
public class ParallelBranchDto {

    private String name;
    private List<StageNodeDto> stages = new ArrayList<>();

    public ParallelBranchDto() {
    }

    public ParallelBranchDto(String name, List<StageNodeDto> stages) {
        this.name = name;
        setStages(stages);
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public List<StageNodeDto> getStages() {
        return Collections.unmodifiableList(stages);
    }

    public void setStages(List<StageNodeDto> stages) {
        this.stages = stages != null ? new ArrayList<>(stages) : new ArrayList<>();
    }

    public JSONObject toJson() {
        JSONObject obj = new JSONObject();
        obj.put("name", name != null ? name : JSONNull.getInstance());
        JSONArray stagesArray = new JSONArray();
        for (StageNodeDto stage : stages) {
            stagesArray.add(stage.toJson());
        }
        obj.put("stages", stagesArray);
        return obj;
    }
}

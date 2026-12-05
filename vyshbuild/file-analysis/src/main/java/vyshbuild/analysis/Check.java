package vyshbuild.analysis;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * critical = true: падение проверки делает весь билд красным.
 * critical = false: предупреждение, на итог не влияет.
 */
public record Check(String name, boolean critical, boolean passed, String message) {

    public Map<String, Object> toMap() {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("name", name);
        map.put("critical", critical);
        map.put("passed", passed);
        map.put("message", message);
        return map;
    }
}

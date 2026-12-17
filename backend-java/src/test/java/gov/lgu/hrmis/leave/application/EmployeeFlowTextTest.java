package gov.lgu.hrmis.leave.application;

import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;

class EmployeeFlowTextTest {
 @Test void employeeTemplatesDoNotAdvertiseObsoleteFeatureBlockers()throws Exception{
  try(var files=Files.list(Path.of("src/main/resources/templates/applications"))){
   for(var file:files.filter(p->!p.getFileName().toString().equals("intake-configuration.html")).toList()){
    var text=Files.readString(file).toLowerCase(Locale.ROOT);
    assertThat(text).as(file.toString()).doesNotContain("commutation cannot be submitted","fully paid ordinary domestic","intake is not available yet","unsupported leave scenario","launch restrictions");
   }
  }
 }
}

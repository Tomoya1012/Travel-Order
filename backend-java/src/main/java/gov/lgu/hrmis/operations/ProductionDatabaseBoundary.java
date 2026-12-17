package gov.lgu.hrmis.operations;

import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;
import org.springframework.jdbc.core.JdbcTemplate;

/** Fail before readiness if the runtime identity owns or can redefine protected objects. */
@Component @Profile("prod")
public class ProductionDatabaseBoundary {
    public ProductionDatabaseBoundary(JdbcTemplate jdbc){
        Boolean unsafe=jdbc.queryForObject("""
            SELECT EXISTS(SELECT 1 FROM pg_roles WHERE rolname=current_user
                AND (rolsuper OR rolcreaterole OR rolcreatedb OR rolreplication OR rolbypassrls))
             OR has_schema_privilege(current_user,current_schema(),'CREATE')
             OR has_database_privilege(current_user,current_database(),'CREATE')
             OR has_database_privilege(current_user,current_database(),'TEMP')
             OR EXISTS(SELECT 1 FROM pg_class c JOIN pg_namespace n ON n.oid=c.relnamespace
                WHERE n.nspname=current_schema() AND pg_has_role(current_user,c.relowner,'MEMBER'))
             OR EXISTS(SELECT 1 FROM pg_proc p JOIN pg_namespace n ON n.oid=p.pronamespace
                WHERE n.nspname=current_schema() AND pg_has_role(current_user,p.proowner,'MEMBER'))
             OR EXISTS(SELECT 1 FROM pg_trigger t JOIN pg_class c ON c.oid=t.tgrelid JOIN pg_namespace n ON n.oid=c.relnamespace
                WHERE n.nspname=current_schema() AND NOT t.tgisinternal AND t.tgenabled<>'O')
            """,Boolean.class);
        if(Boolean.TRUE.equals(unsafe))throw new IllegalStateException("Production runtime database identity has unsafe ownership/privileges or disabled integrity triggers.");
        if(jdbc.queryForObject("SELECT count(*) FROM flyway_schema_history WHERE version='20' AND success",Integer.class)!=1)
            throw new IllegalStateException("Release migration through V20 is required before runtime startup.");
    }
}

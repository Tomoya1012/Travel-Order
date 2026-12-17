package gov.lgu.hrmis.web;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.PropertySource;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ModelAttribute;

@ControllerAdvice
@PropertySource("classpath:branding.properties")
public class BrandingAdvice {
    private final Branding branding;

    public BrandingAdvice(@Value("${hrmis.branding.logo-path}") String logo,
            @Value("${hrmis.branding.lgu-name}") String lgu,
            @Value("${hrmis.branding.system-name}") String system) {
        if (!logo.matches("/images/[A-Za-z0-9_-]+\\.(png|svg|jpg)")) {
            throw new IllegalArgumentException("Branding logo must be a local image in /images/");
        }
        branding = new Branding(logo, lgu, system);
    }

    @ModelAttribute("branding")
    public Branding branding() { return branding; }

    public record Branding(String logoPath, String lguName, String systemName) {}
}

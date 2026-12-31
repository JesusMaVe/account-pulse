package dev.jesusmarentes.accountpulse.query;

import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.web.servlet.config.annotation.ViewControllerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/** The dashboard is a single page: its routes all load index.html. */
@Configuration
@Profile("api")
class DashboardPages implements WebMvcConfigurer {

	@Override
	public void addViewControllers(ViewControllerRegistry registry) {
		for (String path : new String[] {"/account", "/trends"}) {
			registry.addViewController(path).setViewName("forward:/index.html");
		}
	}
}

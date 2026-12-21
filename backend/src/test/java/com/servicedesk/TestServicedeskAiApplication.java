package com.servicedesk;

import org.springframework.boot.SpringApplication;

public class TestServicedeskAiApplication {

	public static void main(String[] args) {
		SpringApplication.from(ServicedeskAiApplication::main).with(TestcontainersConfiguration.class).run(args);
	}

}

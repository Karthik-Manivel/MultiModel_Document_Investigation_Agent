package com.documind;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.test.context.ActiveProfiles;

@SpringBootTest(properties = { "LLM_PROVIDER=none", "LLM_API_KEY=" })
@ActiveProfiles("test")
class DocuMindApplicationTests {

	@Autowired
	private ApplicationContext context;

	@Test
	void contextLoadsWithoutLlmCredentials() {
		assertThat(context.getBeanNamesForType(ChatModel.class)).isEmpty();
	}

}

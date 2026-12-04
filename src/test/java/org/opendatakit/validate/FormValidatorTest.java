package org.opendatakit.validate;

import org.jetbrains.annotations.NotNull;
import org.json.JSONObject;
import org.junit.Test;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Objects;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.is;

public class FormValidatorTest {
    @Test
    public void can_validate_form_and_answers() throws Exception {
        final Path path = getPathOf("form.xml");
        final FormValidator validator = new FormValidator();
        final JSONObject answers = new JSONObject(getContentOf("answers.json"));
        String output = validator.validate(path.toString(), answers);
        String result = getContentOf("result.xml").replaceAll("\n", "");
        result = result.replaceAll("<instanceID>.*</instanceID>", "");
        assertThat(output.replaceAll("<instanceID>.*</instanceID>", "").trim(), is(result));
    }

    @Test
    public void can_validate_form_and_answers_both_from_string() throws Exception {
        final String form = getContentOf("form.xml");
        final FormValidator validator = new FormValidator();
        final JSONObject answers = new JSONObject(getContentOf("answers.json"));
        String output = validator.validate(form.getBytes(StandardCharsets.UTF_8), answers);
        String result = getContentOf("result.xml").replaceAll("\n", "");
        result = result.replaceAll("<instanceID>.*</instanceID>", "");
        assertThat(output.replaceAll("<instanceID>.*</instanceID>", "").trim(), is(result));
    }

    @Test
    public void can_validate_form2_and_answers2() throws Exception {
        final Path path = getPathOf("form2.xml");
        final FormValidator validator = new FormValidator();
        final JSONObject answers = new JSONObject(getContentOf("answers2.json"));
        validator.validate(path.toString(), answers);
    }

    @Test
    public void can_validate_form3_and_answers3() throws Exception {
        final Path path = getPathOf("form3.xml");
        final FormValidator validator = new FormValidator();
        final JSONObject answers = new JSONObject(getContentOf("answers3.json"));
        validator.validate(path.toString(), answers);
    }


    @Test
    public void can_validate_form4_and_answers4() throws Exception {
        final Path path = getPathOf("form4.xml");
        final FormValidator validator = new FormValidator();
        final JSONObject answers = new JSONObject(getContentOf("answers4.json"));
        validator.validate(path.toString(), answers);
    }

    private String getContentOf(@NotNull String filename) throws Exception {
        return readFromInputStream(Objects.requireNonNull(
            FormValidatorTest.class.getClassLoader().getResourceAsStream(filename)
        ));
    }

    private String readFromInputStream(@NotNull InputStream inputStream)
        throws IOException {
        StringBuilder resultStringBuilder = new StringBuilder();
        try (BufferedReader br
                 = new BufferedReader(new InputStreamReader(inputStream))) {
            String line;
            while ((line = br.readLine()) != null) {
                resultStringBuilder.append(line).append("\n");
            }
        }
        return resultStringBuilder.toString();
    }

    private Path getPathOf(@NotNull String filename) throws URISyntaxException {
        return Paths.get(Objects.requireNonNull(
            FormValidatorTest.class.getResource(filename.startsWith("/") ? filename : "/" + filename)
        ).toURI());
    }
}

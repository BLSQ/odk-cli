/*
 * Copyright (C) 2009 Google Inc.
 *
 * Licensed under the Apache License, Version 2.0 (the "License"); you may not use this file except
 * in compliance with the License. You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software distributed under the License
 * is distributed on an "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express
 * or implied. See the License for the specific language governing permissions and limitations under
 * the License.
 */

package org.opendatakit.validate;

import com.beust.jcommander.JCommander;
import org.javarosa.core.model.FormDef;
import org.javarosa.core.model.FormElementStateListener;
import org.javarosa.core.model.ValidateOutcome;
import org.javarosa.core.model.data.AnswerDataFactory;
import org.javarosa.core.model.data.IAnswerData;
import org.javarosa.core.model.data.UncastData;
import org.javarosa.core.model.instance.InstanceInitializationFactory;
import org.javarosa.core.model.instance.TreeElement;
import org.javarosa.core.model.utils.IPreloadHandler;
import org.javarosa.core.reference.ReferenceManager;
import org.javarosa.core.services.PrototypeManager;
import org.javarosa.form.api.FormEntryController;
import org.javarosa.form.api.FormEntryModel;
import org.javarosa.model.xform.XFormSerializingVisitor;
import org.javarosa.model.xform.XFormsModule;
import org.javarosa.xform.parse.ExternalInstanceParser;
import org.javarosa.xform.parse.XFormParser;
import org.javarosa.xform.util.XFormUtils;
import org.jetbrains.annotations.NotNull;
import org.json.JSONObject;
import org.xml.sax.helpers.DefaultHandler;

import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.Iterator;
import java.util.Map;

/**
 * Uses the javarosa-core library to process a form and show errors, if any.
 *
 * @author Adam Lerer (adam.lerer@gmail.com)
 * @author Yaw Anokwa (yanokwa@gmail.com)
 */
public class FormValidator {
    /**
     * Classes needed to serialize objects. Need to put anything from JR in here.
     */
    public final static String[] SERIALIABLE_CLASSES = {
        "org.javarosa.core.services.locale.ResourceFileDataSource", // JavaRosaCoreModule
        "org.javarosa.core.services.locale.TableLocaleSource", // JavaRosaCoreModule
        "org.javarosa.core.model.FormDef",
        "org.javarosa.core.model.SubmissionProfile", // CoreModelModule
        "org.javarosa.core.model.QuestionDef", // CoreModelModule
        "org.javarosa.core.model.GroupDef", // CoreModelModule
        "org.javarosa.core.model.instance.FormInstance", // CoreModelModule
        "org.javarosa.core.model.data.BooleanData", // CoreModelModule
        "org.javarosa.core.model.data.DateData", // CoreModelModule
        "org.javarosa.core.model.data.DateTimeData", // CoreModelModule
        "org.javarosa.core.model.data.DecimalData", // CoreModelModule
        "org.javarosa.core.model.data.GeoPointData", // CoreModelModule
        "org.javarosa.core.model.data.GeoShapeData", // CoreModelModule
        "org.javarosa.core.model.data.GeoTraceData", // CoreModelModule
        "org.javarosa.core.model.data.IntegerData", // CoreModelModule
        "org.javarosa.core.model.data.LongData", // CoreModelModule
        "org.javarosa.core.model.data.MultiPointerAnswerData", // CoreModelModule
        "org.javarosa.core.model.data.PointerAnswerData", // CoreModelModule
        "org.javarosa.core.model.data.SelectMultiData", // CoreModelModule
        "org.javarosa.core.model.data.SelectOneData", // CoreModelModule
        "org.javarosa.core.model.data.StringData", // CoreModelModule
        "org.javarosa.core.model.data.TimeData", // CoreModelModule
        "org.javarosa.core.model.data.UncastData", // CoreModelModule
        "org.javarosa.core.model.data.helper.BasicDataPointer", // CoreModelModule
        "org.javarosa.core.model.actions.SetValueAction" //CoreModelModule
    };

    public static void main(String... argv) {
        try {
            Args args = new Args();
            JCommander.newBuilder().addObject(args).build().parse(argv);
            String result;
            if (args.xmlForm != null) {
                result = new FormValidator().validate(args.xmlForm, new JSONObject(args.answers));
            } else if (args.xmlFormString != null) {
                result = new FormValidator().validate(args.xmlFormString.getBytes(StandardCharsets.UTF_8), new JSONObject(args.answers));
            } else {
                throw new RuntimeException("No XML form was provided");
            }
            System.out.println(result);
            System.exit(0);
        } catch (Exception e) {
            System.err.println(e.getMessage());
            System.exit(1);
        }
    }

    public FormValidator() {
    }

    public String validate(@NotNull String path, @NotNull JSONObject answers) {
        File src = new File(path);
        if (!src.exists()) {
            throw new IllegalArgumentException("File: " + src.getAbsolutePath() + " does not exist.");
        }

        try (FileInputStream fis = new FileInputStream(src)) {
            return validate(fis, answers);
        } catch (IOException e) {
            throw new IllegalArgumentException("Please choose a file before attempting to validate.", e);
        }
        // ignore
    }

    public String validate(@NotNull InputStream xmlSource, @NotNull JSONObject answers) {
        try {
            // first read the whole form into memory since this stream is going to be read twice
            // first for xml validation
            // second for xform validation
            return validate(copyToByteArray(xmlSource), answers);
        } catch (IOException e) {
            throw new RuntimeException("Failed to read XML Input Stream", e);
        }
    }

    public String validate(@NotNull byte[] xformData, @NotNull JSONObject answers) {
        return validate(xformData, answers, Collections.emptyMap());
    }

    public String validate(@NotNull byte[] xformData, @NotNull JSONObject answers, @NotNull Map<String, String> csvs) {
        FormDef fd = parseForm(xformData, csvs);

        // check for runtime errors
        fd.initialize(true, new InstanceInitializationFactory());

        for (Iterator<String> iterator = answers.keys(); iterator.hasNext(); ) {
            String key = iterator.next();
            answerQuestion(fd, key, answers.getString(key));
        }
        FormEntryController fec = new FormEntryController(new FormEntryModel(fd));
        ValidateOutcome outcome = fd.validate();
        if (outcome != null) {
            fec.jumpToIndex(outcome.failedPrompt);
            String question = fd.getMainInstance().resolveReference(outcome.failedPrompt.getReference()).getName();
            String answer = fec.getModel().getQuestionPrompt().getAnswerText();
            throw new QuestionException(question, outcomeMessage(outcome.outcome), answer);
        }
        try {
            XFormSerializingVisitor serializer = new XFormSerializingVisitor();
            return new String(serializer.serializeInstance(fec.getModel().getForm().getInstance()));
        } catch (IOException e) {
            throw new RuntimeException(">> Could not serialize form.", e);
        }
    }

    /** The message of a `FormDef.validate()` failure. */
    @NotNull
    public static String outcomeMessage(int outcome) {
        switch (outcome) {
            case FormEntryController.ANSWER_REQUIRED_BUT_EMPTY:
                return "Answer was required but empty";
            case FormEntryController.ANSWER_CONSTRAINT_VIOLATED:
                return "Answer is violating a constraint";
            default:
                return "Unknown error";
        }
    }

    /**
     * The form definition, parsed but not initialized: the caller initializes it as a new instance, or loads a saved
     * instance into it first (see `com.bluesquare.iaso.InstanceEditor`).
     */
    @NotNull
    public static FormDef parseForm(@NotNull byte[] xformData, @NotNull Map<String, String> csvs) {
        // validate well formed xml
        // errors.info("Checking form...");
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setNamespaceAware(true);
        try {
            DocumentBuilder builder = factory.newDocumentBuilder();
            // the default handler prints `[Fatal Error] ...` on stderr, before odk_cli's JSON: this one only throws
            builder.setErrorHandler(new DefaultHandler());
            builder.parse(new ByteArrayInputStream(xformData));
        } catch (Exception e) {
            throw new RuntimeException(">> XML is invalid.", e);
        }

        // need a list of classes that formdef uses
        // unfortunately, the JR registerModule() functions do more than this.
        // register just the classes that would have been registered by:
        // new JavaRosaCoreModule().registerModule();
        // new CoreModelModule().registerModule();
        // replace with direct call to PrototypeManager
        PrototypeManager.registerPrototypes(SERIALIABLE_CLASSES);
        // initialize XForms module
        new XFormsModule().registerModule();

        // needed to override rms property manager
        org.javarosa.core.services.PropertyManager.setPropertyManager(new StubPropertyManager());

        // For forms with external secondary instances
        final ReferenceManager referenceManager = ReferenceManager.instance();
        referenceManager.addReferenceFactory(new StubReferenceFactory());

        PrototypeManager.registerPrototype("org.opendatakit.validate.StubSetGeopointAction");
        XFormParser.registerActionHandler(StubSetGeopointActionHandler.ELEMENT_NAME, new StubSetGeopointActionHandler());

        // the CSV attachments as external secondary instances (select_one_from_file), read while parsing
        XFormUtils.setExternalInstanceParserFactory(() -> {
            ExternalInstanceParser parser = new ExternalInstanceParser();
            parser.addInstanceProvider(new CsvInstanceProvider(csvs));
            return parser;
        });

        // validate if the xform can be parsed.
        try {
            FormDef fd = XFormUtils.getFormFromInputStream(new ByteArrayInputStream(xformData));
            if (fd == null) {
                throw new RuntimeException(">> Something broke the parser. Try again.");
            }

            // make sure properties get loaded
            fd.getPreloader().addPreloadHandler(new FakePreloadHandler("property"));

            // update evaluation context for function handlers
            fd.getEvaluationContext().addFunctionHandler(new CsvFunctionHandler(csvs));
            return fd;
        } catch (XFormParser.ParseException e) {
            throw new RuntimeException(">> XForm is invalid.", e);
        }
    }

    static private class QuestionException extends RuntimeException {

        QuestionException(String question, String error, String answer) {
            super(new JSONObject().put("question", question).put("error", error).put("answer", answer).toString(0));
        }
    }

    private void answerQuestion(
        @NotNull FormDef formDef,
        @NotNull String name,
        @NotNull String data
    ) {
        TreeElement rootElement = formDef.getInstance().getRoot();
        TreeElement treeElement = findDepthFirst(rootElement, name);
        if (treeElement == null) {
            treeElement = findDepthFirst(rootElement, "_" + name);
        }

        if (treeElement != null) {
            IAnswerData answer = getAnswerForTreeElement(treeElement, data);
            treeElement.setValue(answer);
            treeElement.alertStateObservers(FormElementStateListener.CHANGE_DATA);
            formDef.triggerTriggerables(treeElement.getRef());
        }
    }

    @NotNull
    private IAnswerData getAnswerForTreeElement(@NotNull TreeElement treeElement, String data) {
        UncastData uncastData = new UncastData(data);
        return AnswerDataFactory.templateByDataType(treeElement.getDataType()).cast(uncastData);
    }

    private TreeElement findDepthFirst(@NotNull TreeElement parent, @NotNull String name) {
        int len = parent.getNumChildren();
        for (int i = 0; i < len; ++i) {
            TreeElement e = parent.getChildAt(i);
            if (name.equals(e.getName())) {
                return e;
            } else if (e.getNumChildren() != 0) {
                TreeElement v = findDepthFirst(e, name);
                if (v != null) {
                    return v;
                }
            }
        }
        return null;
    }

    private byte[] copyToByteArray(InputStream input) throws IOException {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        byte[] buffer = new byte[1024];
        int len;
        while ((len = input.read(buffer)) > -1) {
            baos.write(buffer, 0, len);
        }
        baos.flush();

        return baos.toByteArray();
    }

    private static class FakePreloadHandler implements IPreloadHandler {
        String preloadHandled;

        public FakePreloadHandler(String preloadHandled) {
            this.preloadHandled = preloadHandled;
        }

        public boolean handlePostProcess(TreeElement arg0, String arg1) {
            // TODO Auto-generated method stub
            return false;
        }

        public IAnswerData handlePreload(String arg0) {
            // TODO Auto-generated method stub
            return null;
        }

        public String preloadHandled() {
            // TODO Auto-generated method stub
            return preloadHandled;
        }
    }
}

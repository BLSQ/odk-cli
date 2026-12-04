package org.opendatakit.validate;

import com.beust.jcommander.Parameter;

public class Args {
    @Parameter(names = {"-x","--xml-form"}, description = "XMLForm to test against", arity = 1, order = 0)
    public String xmlForm;

    @Parameter(names = {"-xs","--xml-form-string"}, description = "XMLForm to test against, passed as a string", arity = 1, order = 0)
    public String xmlFormString;

    @Parameter(names = {"-a","--answers"}, description = "The answers as JSON", arity = 1, order = 1, required = true)
    public String answers;

    @Parameter(names = "-debug", description = "Debug mode")
    public boolean debug = false;
}

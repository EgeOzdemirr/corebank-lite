package io.github.egeozdemirr.corebank.aml.infrastructure.sanctions;

import io.github.egeozdemirr.corebank.aml.domain.sanctions.InvalidSanctionsListException;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.SanctionsSource;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.xml.sax.SAXException;

/**
 * Reads a list file into a DOM without trusting it: a DOCTYPE is refused, so no entity is expanded and nothing outside
 * the file is fetched (XXE). Elements are found by local name, whatever namespace a publisher's schema version uses.
 */
final class ListDocuments {

    private static final String DISALLOW_DOCTYPE = "http://apache.org/xml/features/disallow-doctype-decl";
    private static final String EXTERNAL_GENERAL_ENTITIES = "http://xml.org/sax/features/external-general-entities";
    private static final String EXTERNAL_PARAMETER_ENTITIES =
            "http://xml.org/sax/features/external-parameter-entities";

    private ListDocuments() {
    }

    static Element root(InputStream xml, SanctionsSource source, String expectedRoot) {
        Document document = parse(xml, source);
        Element root = document.getDocumentElement();
        if (!expectedRoot.equals(root.getLocalName())) {
            throw new InvalidSanctionsListException(source + ": the root element is not " + expectedRoot);
        }
        return root;
    }

    /** The direct children of {@code parent} with this local name, in document order. */
    static List<Element> children(Element parent, String localName) {
        List<Element> children = new ArrayList<>();
        for (Node node = parent.getFirstChild(); node != null; node = node.getNextSibling()) {
            if (node instanceof Element element && localName.equals(element.getLocalName())) {
                children.add(element);
            }
        }
        return children;
    }

    static Optional<Element> child(Element parent, String localName) {
        return children(parent, localName).stream().findFirst();
    }

    /** The stripped text of the first such child, if it has any text. */
    static Optional<String> childText(Element parent, String localName) {
        return child(parent, localName).map(Element::getTextContent).map(String::strip).filter(text -> !text.isEmpty());
    }

    static String requiredChildText(Element parent, String localName, SanctionsSource source) {
        return childText(parent, localName).orElseThrow(() -> new InvalidSanctionsListException(
                source + ": " + parent.getLocalName() + " has no " + localName));
    }

    /** The stripped value of an attribute, if it has one. */
    static Optional<String> attribute(Element element, String name) {
        return Optional.of(element.getAttribute(name).strip()).filter(value -> !value.isEmpty());
    }

    static String requiredAttribute(Element element, String name, SanctionsSource source) {
        return attribute(element, name).orElseThrow(() -> new InvalidSanctionsListException(
                source + ": " + element.getLocalName() + " has no attribute " + name));
    }

    private static Document parse(InputStream xml, SanctionsSource source) {
        try {
            return builder().parse(xml);
        } catch (SAXException | IOException unreadable) {
            throw new InvalidSanctionsListException(source + " is not well-formed XML without a DOCTYPE", unreadable);
        }
    }

    private static DocumentBuilder builder() {
        try {
            DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            factory.setNamespaceAware(true);
            factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
            factory.setFeature(DISALLOW_DOCTYPE, true);
            factory.setFeature(EXTERNAL_GENERAL_ENTITIES, false);
            factory.setFeature(EXTERNAL_PARAMETER_ENTITIES, false);
            factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
            factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
            factory.setXIncludeAware(false);
            factory.setExpandEntityReferences(false);
            DocumentBuilder builder = factory.newDocumentBuilder();
            // A rejected document is reported by the exception only; the default handler would print it to stderr.
            builder.setErrorHandler(null);
            return builder;
        } catch (ParserConfigurationException unsupported) {
            throw new IllegalStateException("The JDK's XML parser lacks a required security feature", unsupported);
        }
    }
}

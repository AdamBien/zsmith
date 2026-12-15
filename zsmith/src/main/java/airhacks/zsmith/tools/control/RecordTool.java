package airhacks.zsmith.tools.control;

/// A tool declared as a record: the components are the tool's input.
///
/// [ToolRegistry#register(Class)] derives the rest by reflection: the name from the class name
/// (`FarewellTool` becomes `farewell`), the description from the mandatory `@Describe` annotation,
/// and the input schema from the components. Each invocation creates a new instance from the
/// model's input, which is why [#execute()] takes no arguments.
///
/// ```java
/// @Describe("Waves farewell by name")
/// record FarewellTool(@Describe("the person to wave at") String name) implements RecordTool {
///     public String execute() {
///         return "farewell " + this.name;
///     }
/// }
/// ```
public interface RecordTool {

    String execute();
}

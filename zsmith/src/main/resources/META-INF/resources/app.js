// the boundary comes first: it loads the store before any control module asks for it
import "./console/boundary/Console.js";
import { keepInTab } from "./console/control/TabStorage.js";

keepInTab();

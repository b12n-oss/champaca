;; Copyright (C) 2026  champaca contributors
;; Derived from OpenLDK, Copyright (C) 2024, 2025, 2026
;;   Anthony Green <green@moxielogic.com>
;;
;; SPDX-License-Identifier: GPL-3.0-or-later WITH Classpath-exception-2.0
;; See COPYING and COPYING.CLASSPATH-EXCEPTION.

;; jolt keeps working after champaca boots. The runtime's Scheme files share
;; jolt's top-level environment, and a definition there with one of jolt's
;; own names (jfloat->string, jclass?, reflect-args, ...) used to replace
;; jolt's, which broke its float printing and Java interop.
;;   jolt example jolt-after-init
(ns examples.jolt-after-init
  (:require [clojure.test :refer [deftest is]]
            [champaca.api :as ldk]))

(defn- jolt-side []
  [(str (float 1.5)) (pr-str (float 0.1)) (str 2.5)
   (str (class (java.util.ArrayList.)))
   (.getName (class "x"))
   (Math/max 1 2)])

;; taken before init! when the file is loaded into a fresh process
(def before (jolt-side))

(ldk/init!)

(deftest jolt-unchanged-by-init
  (is (= ["1.5" "0.1" "2.5" "class java.util.ArrayList" "java.lang.String" 2] (jolt-side)))
  (is (= before (jolt-side)))
  (is (= "1.5" (ldk/invoke-static "java.lang.Float" "toString" 1.5))))

;; The JDK's Terminator registers TERM, INT and HUP at boot. Booted from jolt,
;; that registration is refused, so they stay jolt's and ^C still interrupts a
;; REPL. Java code that registers one after boot asked for it, and gets it.
(deftest shutdown-signals-stay-jolts
  (doseq [nm ["INT" "TERM" "HUP"]]
    (is (= "SIG_DFL" (str (sun.misc.Signal/handle (sun.misc.Signal. nm) sun.misc.SignalHandler/SIG_DFL))) nm))
  (let [hup (ldk/construct "sun.misc.Signal" "HUP")
        dfl (ldk/get-static "sun.misc.SignalHandler" "SIG_DFL")
        ign (ldk/get-static "sun.misc.SignalHandler" "SIG_IGN")]
    (is (identical? dfl (ldk/invoke-static "sun.misc.Signal" "handle" hup ign)))
    (is (= "SIG_IGN" (str (sun.misc.Signal/handle (sun.misc.Signal. "HUP") sun.misc.SignalHandler/SIG_IGN)))
        "jolt's table holds the Java registration")
    (is (identical? ign (ldk/invoke-static "sun.misc.Signal" "handle" hup dfl)))))

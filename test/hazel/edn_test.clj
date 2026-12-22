(ns hazel.edn-test
  (:require [clojure.test :refer [deftest is]]
            [hazel.io.edn :as e]))

(deftest inert-single-value
  (is (= {:x 1/3} (e/read-string "; comment\n{:x 1/3}")))
  (doseq [bad ["" "{} {}" "[1" "#=(System/exit 0)" "#foo 1"
               "#inst \"2026-01-01\"" "#uuid \"00000000-0000-0000-0000-000000000000\""]]
    (is (thrown? clojure.lang.ExceptionInfo (e/read-string bad))))
  (is (thrown? clojure.lang.ExceptionInfo (e/read-string "\"é\"" 3))))

(deftest content-hashing
  (is (= (e/sha256 {:x 1 :y #{3 2}}) (e/sha256 (array-map :y #{2 3} :x 1))))
  (is (not= (e/sha256 {:x 1}) (e/sha256 {:x 2})))
  (is (= {:x [1 2] :set #{:a :b}} (e/read-string (e/canonical {:set #{:b :a} :x [1 2]}))))
  (is (thrown? clojure.lang.ExceptionInfo (e/canonical (fn [] 1))))
  (is (thrown? clojure.lang.ExceptionInfo (e/canonical ##NaN))))

(deftest file-reader-requires-valid-utf8
  (let [path (java.nio.file.Files/createTempFile "hazel-edn-" ".edn"
                                               (make-array java.nio.file.attribute.FileAttribute 0))]
    (try
      ;; A broken UTF-8 sequence inside a quoted string must not silently
      ;; become the replacement character and change the content hash.
      (with-open [stream (java.io.FileOutputStream. (.toFile path))]
        (.write stream (byte-array [(byte 34) (unchecked-byte 0xc3) (byte 34)])))
      (is (thrown-with-msg? clojure.lang.ExceptionInfo #"UTF-8" (e/read-file (.toFile path))))
      (spit (.toFile path) "{:name \"café\"}" :encoding "UTF-8")
      (is (= {:name "café"} (e/read-file (.toFile path))))
      (finally (java.nio.file.Files/deleteIfExists path)))))

(ns hazel.distribution-test
  (:require [clojure.test :refer [deftest is]]
            [hazel.fixtures :as f]
            [hazel.ctmc.projection :as p]
            [hazel.ctmc.generator :as g]
            [hazel.ctmc.uniformization :as u]
            [hazel.analysis.distribution :as d]
            [hazel.math.numeric :as n]
            [hazel.math.probability :as probability]))

(deftest honest-event-interval
  (let [q (g/build (p/enumerate f/birth {:bounds [2]})) r (u/solve q [0] 2)
        event (d/event q r #(>= (first %) 2))
        truth (- 1 (probability/poisson-pmf 0 4) (probability/poisson-pmf 1 4))]
    (is (<= (:lower event) truth (:upper event)))
    (is (thrown? clojure.lang.ExceptionInfo (d/quantile (d/marginal q r 0) 0.5)))
    (is (< (:mean (d/conditional-moments q r first)) 2))))

(deftest normalized-queries
  (let [q (g/build (p/enumerate f/switch)) r (u/solve q [1 0] 100)]
    (is (n/close? 1/3 (d/expectation q r second)))
    (is (= 0 (d/quantile (d/marginal q r 1) 0.5)))
    (is (n/close? 2/9 (:variance (d/conditional-moments q r second))))))

(deftest discrete-quantiles-use-positive-support
  (let [marginal (sorted-map -4 0.0 3 0.25 5 0.75 8 0.0)]
    (is (= 3 (d/quantile marginal 0.0)))
    (is (= 3 (d/quantile marginal 0.25)))
    (is (= 5 (d/quantile marginal 1.0)))
    (is (= 5 (d/quantile (sorted-map 3 0.999999999 5 0.0000000001 8 0.0) 1.0)))))

(deftest discrete-quantiles-reject-invalid-weights
  (is (thrown? clojure.lang.ExceptionInfo (d/quantile (sorted-map 0 -0.25 1 1.25) 0.5)))
  (is (thrown? clojure.lang.ExceptionInfo (d/quantile (sorted-map 0 ##NaN 1 1.0) 0.5))))

(deftest relative-entropy-keeps-finite-log-ratios
  (let [tiny Double/MIN_VALUE
        divergence (probability/kl-divergence [1.0 0.0] [tiny 1.0])]
    (is (Double/isFinite divergence))
    (is (n/close? (- (Math/log tiny)) divergence))
    (is (= ##Inf (probability/kl-divergence [1.0 0.0] [0.0 1.0])))
    (is (= 0.0 (probability/kl-divergence [tiny 1.0] [tiny 1.0])))
    (is (n/close? (Math/log 2.0) (probability/kl-divergence [1.0 0.0] [0.5 0.5])))))
